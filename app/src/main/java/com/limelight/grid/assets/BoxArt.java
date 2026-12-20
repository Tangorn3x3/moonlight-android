package com.limelight.grid.assets;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;

import java.io.File;

/**
 * Loads cached box art in a larger size than the app grid needs and makes backgrounds from it.
 */
public final class BoxArt {
    private static final int POSTER_WIDTH = 300;
    private static final int POSTER_HEIGHT = 400;

    // The backdrop is small, because it's blurred anyway
    private static final int BACKDROP_WIDTH = 240;
    private static final int BLUR_RADIUS = 7;

    // Several passes of a box blur look like a Gaussian blur
    private static final int BLUR_PASSES = 3;
    private static final int DIM_COLOR = 0xB0000000;

    // Faces and titles are usually in the upper part of a poster
    private static final double CROP_LEFT_PART = 0.5;
    private static final double CROP_TOP_PART = 0.25;

    private BoxArt() {
    }

    /**
     * Returns null if the box art hasn't been downloaded yet. This reads from the disk.
     */
    public static Bitmap loadPoster(Context context, String computerUuid, int appId) {
        File posterFile = new DiskAssetLoader(context).getFile(computerUuid, appId);
        if (!posterFile.exists()) {
            return null;
        }

        BitmapFactory.Options decodeOptions = new BitmapFactory.Options();
        decodeOptions.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(posterFile.getPath(), decodeOptions);
        decodeOptions.inSampleSize = DiskAssetLoader.calculateInSampleSize(decodeOptions, POSTER_WIDTH, POSTER_HEIGHT);
        decodeOptions.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(posterFile.getPath(), decodeOptions);
    }

    /**
     * Makes a dark blurred background with the given width to height ratio.
     */
    public static Bitmap createBackdrop(Bitmap poster, double aspectRatio) {
        int width = Math.min(poster.getWidth(), (int) (poster.getHeight() * aspectRatio));
        int height = Math.min(poster.getHeight(), (int) (poster.getWidth() / aspectRatio));
        Bitmap croppedPoster = Bitmap.createBitmap(poster, (int) ((poster.getWidth() - width) * CROP_LEFT_PART),
                (int) ((poster.getHeight() - height) * CROP_TOP_PART), width, height);

        int backdropHeight = (int) (BACKDROP_WIDTH / aspectRatio);
        Bitmap backdrop = Bitmap.createScaledBitmap(croppedPoster, BACKDROP_WIDTH, backdropHeight, true)
                .copy(Bitmap.Config.ARGB_8888, true);
        blur(backdrop);
        new Canvas(backdrop).drawColor(DIM_COLOR);
        return backdrop;
    }

    private static void blur(Bitmap image) {
        int width = image.getWidth();
        int height = image.getHeight();
        int[] pixels = new int[width * height];
        image.getPixels(pixels, 0, width, 0, 0, width, height);
        for (int i = 0; i < BLUR_PASSES; i++) {
            // Each call also swaps the rows and columns, so the second one blurs the other direction
            pixels = blurRowsAndTranspose(pixels, width, height);
            pixels = blurRowsAndTranspose(pixels, height, width);
        }
        image.setPixels(pixels, 0, width, 0, 0, width, height);
    }

    private static int[] blurRowsAndTranspose(int[] source, int width, int height) {
        int[] target = new int[source.length];
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                target[column * height + row] = averageColor(source, row * width, column, width);
            }
        }
        return target;
    }

    private static int averageColor(int[] source, int rowStart, int column, int width) {
        int red = 0;
        int green = 0;
        int blue = 0;
        int count = 0;
        for (int i = Math.max(0, column - BLUR_RADIUS); i <= Math.min(width - 1, column + BLUR_RADIUS); i++) {
            int pixel = source[rowStart + i];
            red += Color.red(pixel);
            green += Color.green(pixel);
            blue += Color.blue(pixel);
            count++;
        }
        return Color.rgb(red / count, green / count, blue / count);
    }
}
