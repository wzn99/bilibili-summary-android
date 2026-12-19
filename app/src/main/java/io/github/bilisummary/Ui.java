package io.github.bilisummary;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;

final class Ui {
    static int BG, INK, MUTED, ACCENT, TINT, LINE, SURFACE, ON_ACCENT;

    static boolean applyTheme(Activity activity, String appearance) {
        boolean dark = configure(activity, appearance);
        activity.setTheme(dark ? R.style.AppThemeDark : R.style.AppTheme);
        return dark;
    }

    static boolean configure(Context context, String appearance) {
        boolean dark =
                "dark".equals(appearance)
                        || ("system".equals(appearance)
                                && (context.getResources().getConfiguration().uiMode
                                                & Configuration.UI_MODE_NIGHT_MASK)
                                        == Configuration.UI_MODE_NIGHT_YES);
        if (dark) {
            BG = 0xff121316;
            INK = 0xffF1F2F4;
            MUTED = 0xffA9AFB8;
            ACCENT = 0xff59CFFF;
            TINT = 0xff123545;
            LINE = 0xff30343A;
            SURFACE = 0xff191A1D;
            ON_ACCENT = 0xff102028;
        } else {
            BG = 0xffF5F6F8;
            INK = 0xff17181A;
            MUTED = 0xff626975;
            ACCENT = 0xff0078A5;
            TINT = 0xffE3F5FC;
            LINE = 0xffE3E6EB;
            SURFACE = 0xffffffff;
            ON_ACCENT = 0xffffffff;
        }
        return dark;
    }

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
        GradientDrawable frame = shape(SURFACE, 16, c);
        frame.setStroke(Math.max(1, dp(c, 0.75f)), LINE);
        l.setBackground(frame);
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
        TextView b = text(c, label, 15, primary ? ON_ACCENT : ACCENT, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 48));
        b.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        b.setBackground(shape(primary ? ACCENT : TINT, 12, c));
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
            // Hide keys without invoking vendor keyboards that disable pasting.
            e.setInputType(
                    android.text.InputType.TYPE_CLASS_TEXT
                            | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setTransformationMethod(
                    android.text.method.PasswordTransformationMethod.getInstance());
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
        t.setBackground(shape(TINT, 8, c));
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
