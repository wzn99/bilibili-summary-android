package io.github.bilisummary;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;

final class Ui {
    static final int BG = 0xffF8F7F4,
            INK = 0xff252A32,
            MUTED = 0xff7C828B,
            ACCENT = 0xffDE5B78,
            PINK = 0xffFCECF0,
            LINE = 0xffEBE9E6,
            WHITE = 0xffffffff;

    static int dp(Context c, float n) {
        return Math.round(c.getResources().getDisplayMetrics().density * n);
    }

    static GradientDrawable shape(int color, float radius, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radius));
        return d;
    }

    static TextView text(Context c, String value, int size, int color, boolean bold) {
        TextView v = new TextView(c);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setLineSpacing(dp(c, 3), 1);
        if (bold) v.setTypeface(null, Typeface.BOLD);
        return v;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout card(Context c, LinearLayout parent) {
        LinearLayout l = column(c);
        l.setPadding(dp(c, 20), dp(c, 20), dp(c, 20), dp(c, 20));
        l.setBackground(shape(WHITE, 22, c));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(c, 16);
        parent.addView(l, p);
        return l;
    }

    static void gap(LinearLayout parent, int size) {
        View v = new View(parent.getContext());
        parent.addView(v, new LinearLayout.LayoutParams(1, dp(parent.getContext(), size)));
    }

    static TextView button(Context c, String label, boolean primary, Runnable click) {
        TextView b = text(c, label, 15, primary ? WHITE : ACCENT, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 48));
        b.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        b.setBackground(shape(primary ? ACCENT : PINK, 14, c));
        b.setOnClickListener(v -> click.run());
        b.setFocusable(true);
        return b;
    }

    static EditText field(
            Context c, LinearLayout parent, String label, String value, boolean secret) {
        if (!label.isEmpty()) {
            parent.addView(text(c, label, 13, MUTED, true));
            gap(parent, 7);
        }
        EditText e = new EditText(c);
        e.setTextSize(15);
        e.setTextColor(INK);
        e.setHintTextColor(MUTED);
        e.setSingleLine(true);
        e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        e.setBackground(shape(BG, 12, c));
        e.setText(value);
        if (secret) {
            // Password input variations can trigger vendor "secure keyboards", which commonly
            // disable clipboard paste. API keys remain visible here so they can be pasted and
            // checked before saving; Store encrypts them at rest with Android Keystore.
            e.setInputType(
                    android.text.InputType.TYPE_CLASS_TEXT
                            | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            e.setSaveEnabled(false);
        } else
            e.setInputType(
                    android.text.InputType.TYPE_CLASS_TEXT
                            | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        parent.addView(e, new LinearLayout.LayoutParams(-1, -2));
        gap(parent, 15);
        return e;
    }

    static TextView tag(Context c, String value) {
        TextView t = text(c, value, 11, ACCENT, true);
        t.setPadding(dp(c, 9), dp(c, 4), dp(c, 9), dp(c, 4));
        t.setBackground(shape(PINK, 8, c));
        return t;
    }

    static final class Icon extends View {
        private final int kind, color;
        private final Paint p = new Paint(3);
        private final Path path = new Path();

        public Icon(Context c) {
            this(c, 0, ACCENT);
        }

        Icon(Context c, int kind, int color) {
            super(c);
            this.kind = kind;
            this.color = color;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.save();
            canvas.scale(getWidth() / 24f, getHeight() / 24f);
            p.setColor(color);
            p.setStrokeWidth(1.7f);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            if (kind == 0) {
                canvas.drawRoundRect(3, 4, 21, 20, 4, 4, p);
                path.reset();
                path.moveTo(10, 8);
                path.lineTo(16, 12);
                path.lineTo(10, 16);
                path.close();
                canvas.drawPath(path, p);
            }
            if (kind == 1) {
                canvas.drawCircle(12, 12, 9, p);
                canvas.drawLine(12, 7, 12, 12, p);
                canvas.drawLine(12, 12, 16, 14, p);
            }
            if (kind == 2) {
                canvas.drawRoundRect(5, 3, 19, 21, 2, 2, p);
                canvas.drawLine(9, 8, 15, 8, p);
                canvas.drawLine(9, 12, 15, 12, p);
                canvas.drawLine(9, 16, 13, 16, p);
            }
            if (kind == 3) {
                canvas.drawCircle(12, 12, 4, p);
                canvas.drawCircle(12, 12, 9, p);
                for (int i = 0; i < 4; i++) {
                    canvas.save();
                    canvas.rotate(i * 90, 12, 12);
                    canvas.drawLine(12, 1, 12, 4, p);
                    canvas.restore();
                }
            }
            canvas.restore();
        }
    }
}
