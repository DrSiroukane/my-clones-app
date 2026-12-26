package app.myclones;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Locale;

/** Icons for the grid and for recent apps. */
final class Icons {
    private static final int SIZE = 192;

    private Icons() {
    }

    private static File file(Context c, Space s) {
        return new File(Spaces.folder(c, s.id), "icon.png");
    }

    static boolean known(Context c, Space s) {
        return file(c, s).exists() || app(c, s) != null;
    }

    /** Keeps the picture a website offers for itself. */
    static void keep(Context c, Space s, Bitmap b) {
        File f = file(c, s), tmp = new File(f.getPath() + ".tmp");
        try {
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                Bitmap.createScaledBitmap(b, SIZE, SIZE, true).compress(Bitmap.CompressFormat.PNG, 100, out);
            } finally {
                out.close();
            }
            if (!tmp.renameTo(f)) throw new IOException("rename");
        } catch (IOException e) {
            android.util.Log.w("MyClones", "icon", e);
        }
    }

    /** The installed Claude app's own icon, for copies of claude.ai. */
    private static Drawable app(Context c, Space s) {
        if (!WebAddress.host(s.url).equals("claude.ai")) return null;
        try {
            return c.getPackageManager().getApplicationIcon("com.anthropic.claude");
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** The site's picture, or its first letter. With a number, the number sits in the corner. */
    static Bitmap draw(Context c, Space s, boolean numbered) {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        Drawable d = app(c, s);
        Bitmap saved = d == null ? BitmapFactory.decodeFile(file(c, s).getPath()) : null;
        if (d != null) {
            d.setBounds(0, 0, SIZE, SIZE);
            d.draw(canvas);
        } else {
            canvas.save();
            Path round = new Path();
            round.addRoundRect(new RectF(0, 0, SIZE, SIZE), 48, 48, Path.Direction.CW);
            canvas.clipPath(round);
            if (saved != null) {
                canvas.drawColor(Color.WHITE);
                canvas.drawBitmap(saved, null, new RectF(0, 0, SIZE, SIZE), new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
            } else {
                canvas.drawColor(c.getColor(R.color.icon_back));
                String host = WebAddress.host(s.url);
                letter(canvas, host.length() == 0 ? "?" : host.substring(0, 1).toUpperCase(Locale.ROOT), SIZE / 2f, SIZE / 2f, 96);
            }
            canvas.restore();
        }
        if (numbered) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            float at = SIZE - 34;
            p.setColor(Color.WHITE);
            canvas.drawCircle(at, at, 34, p);
            p.setColor(c.getColor(R.color.icon_back));
            canvas.drawCircle(at, at, 29, p);
            letter(canvas, String.valueOf(s.number), at, at, s.number < 10 ? 38 : 30);
        }
        return b;
    }

    private static void letter(Canvas canvas, String text, float x, float y, int size) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTextSize(size);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        canvas.drawText(text, x, y - (p.ascent() + p.descent()) / 2, p);
    }
}
