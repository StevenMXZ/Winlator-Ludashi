package com.winlator.cmod.core;

import android.graphics.Bitmap;
import android.graphics.Color;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public abstract class MSBitmap {
    public static Bitmap open(File targetFile) {
        if (!targetFile.isFile()) return null;
        byte[] bytes = FileUtils.read(targetFile);
        if (bytes == null) return null;

        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (data.getShort() != 0x4d42) return null;

        int fileSize = data.getInt();
        if (fileSize > targetFile.length()) return null;

        data.getInt();
        int dataOffset = data.getInt();
        int infoHeaderSize = data.getInt();
        int width = data.getInt();
        int height = data.getInt();
        short planes = data.getShort();
        short bitCount = data.getShort();
        int compression = data.getInt();
        int imageSize = data.getInt();
        int hr = data.getInt();
        int vr = data.getInt();
        int colorsUsed = data.getInt();
        int colorsImportant = data.getInt();

        if (width == 0 || height == 0) return null;

        boolean invertY = true;
        if (height < 0) {
            height *= -1;
            invertY = false;
        }

        ByteBuffer pixels = ByteBuffer.allocate(width * height * 4);
        byte r1 = 0, g1 = 0, b1 = 0, r2 = 0, g2 = 0, b2 = 0;
        boolean started = false;
        boolean blank = true;
        for (int y = height - 1, i = data.position(), j, line; y >= 0; y--) {
            line = invertY ? y : height - 1 - y;

            for (int x = 0; x < width; x++) {
                j = line * width * 4 + x * 4;
                b1 = data.get(i++);
                g1 = data.get(i++);
                r1 = data.get(i++);
                pixels.put(j+2, b1);
                pixels.put(j+1, g1);
                pixels.put(j+0, r1);
                pixels.put(j+3, (byte)255);

                if (!started) {
                    b2 = b1;
                    g2 = g1;
                    r2 = r1;
                    started = true;
                }
                else if (r1 != r2 || b1 != b2 || g1 != g2) {
                    blank = false;
                }
            }

            i += width % 4;
        }

        if (blank) return null;

        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.copyPixelsFromBuffer(pixels);
        return bitmap;
    }

    public static boolean create(Bitmap bitmap, File outputFile) {
        int width = bitmap.getWidth(), height = bitmap.getHeight();
        long imageSize = (long) width * height * 4;
        if (imageSize > Integer.MAX_VALUE - 54) return false;
        File stage = null;
        try {
            stage = File.createTempFile(".bitmap-", ".tmp", outputFile.getAbsoluteFile().getParentFile());
            ByteBuffer header = ByteBuffer.allocate(54).order(ByteOrder.LITTLE_ENDIAN);
            header.putShort((short) 0x4d42).putInt(54 + (int) imageSize).putInt(0).putInt(54);
            header.putInt(40).putInt(width).putInt(height).putShort((short) 1).putShort((short) 32);
            header.putInt(0).putInt((int) imageSize).putInt(0).putInt(0).putInt(0).putInt(0);
            // Small batches avoid both whole-image copies and a JNI call per row.
            int rowsPerBatch = Math.min(height, 16);
            int[] pixels = new int[width * rowsPerBatch];
            byte[] row = new byte[pixels.length * 4];
            try (java.io.BufferedOutputStream out = new java.io.BufferedOutputStream(new FileOutputStream(stage), 65536)) {
                out.write(header.array());
                for (int bottom = height; bottom > 0;) {
                    int rows = Math.min(rowsPerBatch, bottom);
                    int top = bottom - rows;
                    bitmap.getPixels(pixels, 0, width, 0, top, width, rows);
                    int offset = 0;
                    for (int y = rows - 1; y >= 0; --y) for (int x = 0; x < width; ++x) {
                        int pixel = pixels[y * width + x];
                        row[offset++] = (byte) pixel;
                        row[offset++] = (byte) (pixel >> 8);
                        row[offset++] = (byte) (pixel >> 16);
                        row[offset++] = (byte) 255;
                    }
                    out.write(row, 0, offset);
                    bottom = top;
                }
            }
            return stage.renameTo(outputFile);
        } catch (IOException error) { return false; }
        finally { if (stage != null) stage.delete(); }
    }
}
