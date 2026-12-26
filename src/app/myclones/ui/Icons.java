package app.myclones.ui;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.util.Locale;

import app.myclones.R;

/** Draws the two layers of a web copy's icon: the app's own picture, and its number on top. */
final class Icons {
    private static final int SIZE = 432; // 108 units at the highest density; launchers crop the outer third

    private Icons() {
    }

    static byte[] back(Context c, String original, String label) {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        Drawable d = null;
        try {
            d = c.getPackageManager().getApplicationIcon(original);
        } catch (PackageManager.NameNotFoundException none) {
            // a website without an app: use its first letter
        }
        if (d == null) {
            canvas.drawColor(c.getColor(R.color.icon_back));
            Paint p = text(190);
            String s = label.trim().length() == 0 ? "W" : label.trim().substring(0, 1).toUpperCase(Locale.getDefault());
            canvas.drawText(s, SIZE / 2f, SIZE / 2f - (p.ascent() + p.descent()) / 2, p);
        } else if (!layers(d, canvas)) {
            canvas.drawColor(Color.WHITE);
            d.setBounds(96, 96, SIZE - 96, SIZE - 96);
            d.draw(canvas);
        }
        return png(b);
    }

    /** Draws an adaptive icon uncropped, so the launcher can give it the usual shape. */
    private static boolean layers(Drawable d, Canvas canvas) {
        if (Build.VERSION.SDK_INT < 26 || !d.getClass().getName().equals("android.graphics.drawable.AdaptiveIconDrawable")) return false;
        try {
            for (String layer : new String[]{"getBackground", "getForeground"}) {
                Drawable part = (Drawable) d.getClass().getMethod(layer).invoke(d);
                if (part == null) continue;
                part.setBounds(0, 0, SIZE, SIZE);
                part.draw(canvas);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static byte[] front(Context c, int number) {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float at = 286;
        p.setColor(Color.WHITE);
        canvas.drawCircle(at, at, 46, p);
        p.setColor(c.getColor(R.color.icon_back));
        canvas.drawCircle(at, at, 40, p);
        Paint t = text(number < 10 ? 54 : 42);
        canvas.drawText(String.valueOf(number), at, at - (t.ascent() + t.descent()) / 2, t);
        return png(b);
    }

    private static Paint text(int size) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTextSize(size);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return p;
    }

    private static byte[] png(Bitmap b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, out);
        b.recycle();
        return out.toByteArray();
    }
}
