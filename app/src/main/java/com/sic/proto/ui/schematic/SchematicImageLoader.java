package com.sic.proto.ui.schematic;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.pdf.PdfRenderer;
// The androidx version would be a new dependency; only the orientation of a JPEG is read here.
//noinspection ExifInterface
import android.media.ExifInterface;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Turns a photo or the first page of a PDF into a JPEG of at most {@link #MAX_SIDE_PX} for Gemini
 * (TASK-013). Large photos are decoded already reduced, so a 50 MP picture does not need 200 MB.
 * Call from a background thread.
 */
final class SchematicImageLoader {

    static final int MAX_SIDE_PX = 1600;
    private static final int JPEG_QUALITY = 82;
    private static final int MAX_PDF_BYTES = 40 * 1024 * 1024;

    /** The file could not be turned into a picture. */
    static final class ImageException extends Exception {
        final boolean pdf;

        ImageException(boolean pdf, @Nullable Throwable cause) {
            super(cause);
            this.pdf = pdf;
        }
    }

    private SchematicImageLoader() {
    }

    @NonNull
    static byte[] loadJpeg(@NonNull Context context, @NonNull Uri uri) throws ImageException {
        boolean pdf = false;
        try {
            pdf = isPdf(context.getContentResolver(), uri);
            Bitmap bitmap = pdf ? renderPdf(context, uri)
                    : decodePhoto(context.getContentResolver(), uri);
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream(512 * 1024);
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                    throw new IOException("JPEG compression failed");
                }
                return out.toByteArray();
            } finally {
                bitmap.recycle();
            }
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            // RuntimeException: SecurityException for a protected PDF or a lost permission.
            throw new ImageException(pdf, e);
        }
    }

    /** By file signature; the provider's MIME type is not always right. */
    private static boolean isPdf(@NonNull ContentResolver resolver, @NonNull Uri uri)
            throws IOException {
        try (InputStream in = open(resolver, uri)) {
            byte[] head = new byte[5];
            int read = 0;
            int n;
            while (read < head.length && (n = in.read(head, read, head.length - read)) > 0) {
                read += n;
            }
            return read == 5 && head[0] == '%' && head[1] == 'P' && head[2] == 'D'
                    && head[3] == 'F' && head[4] == '-';
        }
    }

    // ------------------------------------------------------------------ photo

    @NonNull
    private static Bitmap decodePhoto(@NonNull ContentResolver resolver, @NonNull Uri uri)
            throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream in = open(resolver, uri)) {
            BitmapFactory.decodeStream(in, null, options);
        }
        int longSide = Math.max(options.outWidth, options.outHeight);
        if (longSide <= 0) {
            throw new IOException("Not a picture");
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (longSide / (options.inSampleSize * 2) >= MAX_SIDE_PX) {
            options.inSampleSize *= 2;
        }
        Bitmap source;
        try (InputStream in = open(resolver, uri)) {
            source = BitmapFactory.decodeStream(in, null, options);
        }
        if (source == null) {
            throw new IOException("Picture cannot be decoded");
        }
        try {
            return scaledOnWhite(source, rotationDegrees(resolver, uri));
        } finally {
            source.recycle();
        }
    }

    /** Scaled to the limit, upright, on white: transparent schematics would turn black in JPEG. */
    @NonNull
    private static Bitmap scaledOnWhite(@NonNull Bitmap source, int rotationDeg) {
        float scale = Math.min(1f,
                (float) MAX_SIDE_PX / Math.max(source.getWidth(), source.getHeight()));
        int w = Math.max(1, Math.round(source.getWidth() * scale));
        int h = Math.max(1, Math.round(source.getHeight() * scale));
        boolean swap = rotationDeg % 180 != 0;
        Bitmap out = Bitmap.createBitmap(swap ? h : w, swap ? w : h, Bitmap.Config.ARGB_8888);
        Matrix m = new Matrix();
        m.postScale((float) w / source.getWidth(), (float) h / source.getHeight());
        m.postTranslate(-w / 2f, -h / 2f);
        m.postRotate(rotationDeg);
        m.postTranslate(out.getWidth() / 2f, out.getHeight() / 2f);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(source, m, new Paint(Paint.FILTER_BITMAP_FLAG));
        return out;
    }

    private static int rotationDegrees(@NonNull ContentResolver resolver, @NonNull Uri uri) {
        try (InputStream in = open(resolver, uri)) {
            switch (new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL)) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    return 90;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    return 180;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    return 270;
                default:
                    return 0;
            }
        } catch (IOException | RuntimeException e) {
            return 0; // no EXIF (PNG, screenshots): the picture is upright already
        }
    }

    // ------------------------------------------------------------------ PDF

    /** The first page on white. {@link PdfRenderer} needs a seekable file, hence the copy. */
    @NonNull
    private static Bitmap renderPdf(@NonNull Context context, @NonNull Uri uri)
            throws IOException {
        File copy = File.createTempFile("schematic", ".pdf", context.getCacheDir());
        try {
            copyLimited(context.getContentResolver(), uri, copy);
            try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(
                    copy, ParcelFileDescriptor.MODE_READ_ONLY);
                    PdfRenderer renderer = new PdfRenderer(fd)) {
                if (renderer.getPageCount() == 0) {
                    throw new IOException("PDF has no pages");
                }
                try (PdfRenderer.Page page = renderer.openPage(0)) {
                    float scale = (float) MAX_SIDE_PX
                            / Math.max(page.getWidth(), page.getHeight());
                    Bitmap out = Bitmap.createBitmap(
                            Math.max(1, Math.round(page.getWidth() * scale)),
                            Math.max(1, Math.round(page.getHeight() * scale)),
                            Bitmap.Config.ARGB_8888);
                    out.eraseColor(Color.WHITE);
                    page.render(out, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    return out;
                }
            }
        } finally {
            //noinspection ResultOfMethodCallIgnored
            copy.delete();
        }
    }

    private static void copyLimited(@NonNull ContentResolver resolver, @NonNull Uri uri,
            @NonNull File target) throws IOException {
        try (InputStream in = open(resolver, uri);
                OutputStream out = new FileOutputStream(target)) {
            byte[] chunk = new byte[16 * 1024];
            int total = 0;
            int n;
            while ((n = in.read(chunk)) != -1) {
                total += n;
                if (total > MAX_PDF_BYTES) {
                    throw new IOException("PDF is too large");
                }
                out.write(chunk, 0, n);
            }
        }
    }

    @NonNull
    private static InputStream open(@NonNull ContentResolver resolver, @NonNull Uri uri)
            throws IOException {
        InputStream in = resolver.openInputStream(uri);
        if (in == null) {
            throw new FileNotFoundException(uri.toString());
        }
        return in;
    }
}
