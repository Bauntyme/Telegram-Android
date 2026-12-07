package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;

import org.telegram.messenger.AeroConfig;
import org.telegram.messenger.AeroUpdateManager;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.Theme;

public class AeroUpdateBanner extends FrameLayout {

    private final Theme.ResourcesProvider resourcesProvider;
    private final LinearLayout cardContainer;
    private final TextView titleView;
    private final TextView subtitleView;
    private final TextView downloadBtn;
    private final View closeBtn;
    private final GradientDrawable cardBgDrawable = new GradientDrawable();

    private AeroUpdateManager.UpdateInfo currentInfo;
    private Runnable dismissCallback;

    public AeroUpdateBanner(@NonNull Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setVisibility(GONE);
        setClipChildren(false);
        setClipToPadding(false);

        cardContainer = new LinearLayout(context);
        cardContainer.setOrientation(LinearLayout.VERTICAL);
        cardContainer.setPadding(dp(14), dp(12), dp(14), dp(12));
        if (Build.VERSION.SDK_INT >= 21) {
            cardContainer.setElevation(dp(8));
        }

        // Top Row: Sparkle/Update Badge + Title/Subtitle + Crisp X Close Button
        LinearLayout topRow = new LinearLayout(context);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        View badgeIcon = new View(context) {
            private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path arrowPath = new Path();
            private final RectF box = new RectF();

            {
                iconPaint.setColor(Color.WHITE);
                iconPaint.setStyle(Paint.Style.STROKE);
                iconPaint.setStrokeWidth(dp(2f));
                iconPaint.setStrokeCap(Paint.Cap.ROUND);
                iconPaint.setStrokeJoin(Paint.Join.ROUND);
            }

            @Override
            protected void onDraw(Canvas canvas) {
                float w = getWidth();
                float h = getHeight();
                if (w <= 0 || h <= 0) return;
                bgPaint.setShader(new LinearGradient(0, 0, w, h, 0xFF4D19B1, 0xFF6F5ADC, Shader.TileMode.CLAMP));
                box.set(0, 0, w, h);
                canvas.drawRoundRect(box, dp(11), dp(11), bgPaint);

                float cx = w * 0.5f;
                float cy = h * 0.5f;
                arrowPath.reset();
                arrowPath.moveTo(cx, cy - dp(6));
                arrowPath.lineTo(cx, cy + dp(4.5f));
                arrowPath.moveTo(cx - dp(4.5f), cy + dp(0.5f));
                arrowPath.lineTo(cx, cy + dp(5f));
                arrowPath.lineTo(cx + dp(4.5f), cy + dp(0.5f));
                arrowPath.moveTo(cx - dp(5f), cy + dp(7.5f));
                arrowPath.lineTo(cx + dp(5f), cy + dp(7.5f));
                canvas.drawPath(arrowPath, iconPaint);
            }
        };
        topRow.addView(badgeIcon, LayoutHelper.createLinear(38, 38, Gravity.TOP, 0, 1, 11, 0));

        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);

        titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14.5f);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setMaxLines(1);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        subtitleView = new TextView(context);
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.2f);
        subtitleView.setMaxLines(2);
        subtitleView.setLineSpacing(dp(1.5f), 1.0f);
        subtitleView.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        topRow.addView(textCol, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

        // Explicit X dismiss button (top-right)
        closeBtn = new View(context) {
            private final Paint crossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

            {
                crossPaint.setStyle(Paint.Style.STROKE);
                crossPaint.setStrokeWidth(dp(1.8f));
                crossPaint.setStrokeCap(Paint.Cap.ROUND);
            }

            @Override
            protected void onDraw(Canvas canvas) {
                float cx = getWidth() * 0.5f;
                float cy = getHeight() * 0.5f;
                float r = dp(4.8f);
                int c = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider);
                crossPaint.setColor(c);
                canvas.drawLine(cx - r, cy - r, cx + r, cy + r, crossPaint);
                canvas.drawLine(cx + r, cy - r, cx - r, cy + r, crossPaint);
            }
        };
        closeBtn.setContentDescription(AeroConfig.tr("Yopish", "Ёпиш"));
        closeBtn.setBackground(Theme.createSelectorDrawable(0x226F5ADC, Theme.RIPPLE_MASK_CIRCLE_20DP));
        closeBtn.setOnClickListener(v -> dismissAnimated());
        topRow.addView(closeBtn, LayoutHelper.createLinear(32, 32, Gravity.TOP, 6, -2, -4, 0));

        cardContainer.addView(topRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        // Bottom Action Row: Download Pill CTA
        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

        downloadBtn = new TextView(context);
        downloadBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        downloadBtn.setTypeface(AndroidUtilities.bold());
        downloadBtn.setTextColor(Color.WHITE);
        downloadBtn.setGravity(Gravity.CENTER);
        downloadBtn.setPadding(dp(16), dp(7), dp(16), dp(7));
        GradientDrawable btnGrad = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF4D19B1, 0xFF6F5ADC}
        );
        btnGrad.setCornerRadius(dp(99));
        downloadBtn.setBackground(btnGrad);
        downloadBtn.setOnClickListener(v -> {
            AeroUpdateManager.UpdateInfo info = currentInfo;
            if (info == null) return;
            String targetUrl = !TextUtils.isEmpty(info.downloadUrl) ? info.downloadUrl : info.releaseUrl;
            if (!TextUtils.isEmpty(targetUrl)) {
                Browser.openUrl(getContext(), targetUrl);
            }
        });
        btnRow.addView(downloadBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32));

        cardContainer.addView(btnRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 10, 0, 0));

        addView(cardContainer, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        updateColors();
    }

    public void updateColors() {
        int bgColor = Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider);
        int textColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        int subColor = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider);
        boolean dark = Theme.getCurrentTheme() != null && Theme.getCurrentTheme().isDark();
        int strokeColor = dark ? 0x3D9FF0EC : 0x334D19B1;

        cardBgDrawable.setCornerRadius(dp(18));
        cardBgDrawable.setColor(dark ? 0xF5151924 : bgColor);
        cardBgDrawable.setStroke(dp(1), strokeColor);
        cardContainer.setBackground(cardBgDrawable);

        titleView.setTextColor(textColor);
        subtitleView.setTextColor(subColor);
        closeBtn.invalidate();
    }

    public void showUpdate(AeroUpdateManager.UpdateInfo info, Runnable onDismissed) {
        if (info == null || !info.hasUpdate || info.dismissed) {
            return;
        }
        this.currentInfo = info;
        this.dismissCallback = onDismissed;

        String verStr = TextUtils.isEmpty(info.versionLabel) ? info.tagName : ("v" + info.versionLabel);
        titleView.setText(AeroConfig.tr(
                "AeroGram " + verStr + " chiqdi",
                "AeroGram " + verStr + " чиқди"
        ));

        String sizeText = info.sizeBytes > 0 ? (" (" + AndroidUtilities.formatFileSize(info.sizeBytes) + ")") : "";
        String noteSnippet = extractSummaryLine(info.notes);
        if (TextUtils.isEmpty(noteSnippet)) {
            noteSnippet = AeroConfig.tr(
                    "Yangi Telegram imkoniyatlari, xavfsizlik va tezkor interfeys tayyor.",
                    "Янги Telegram имкониятлари, хавфсизлик ва тезкор интерфейс тайёр."
            );
        }
        subtitleView.setText(noteSnippet);
        downloadBtn.setText(AeroConfig.tr("Yuklab olish", "Юклаб олиш") + sizeText);

        updateColors();
        if (getVisibility() != VISIBLE) {
            setVisibility(VISIBLE);
            cardContainer.setAlpha(0f);
            cardContainer.setTranslationY(dp(24));
            cardContainer.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(260)
                    .setInterpolator(new DecelerateInterpolator(1.6f))
                    .start();
        }
    }

    public void dismissAnimated() {
        AeroUpdateManager.UpdateInfo info = currentInfo;
        if (info != null) {
            AeroUpdateManager.dismissUpdate(info.tagName);
        }
        cardContainer.animate()
                .alpha(0f)
                .translationY(dp(20))
                .setDuration(190)
                .withEndAction(() -> {
                    setVisibility(GONE);
                    cardContainer.setAlpha(1f);
                    cardContainer.setTranslationY(0f);
                    if (dismissCallback != null) {
                        dismissCallback.run();
                    }
                })
                .start();
    }

    private static String extractSummaryLine(String notes) {
        if (TextUtils.isEmpty(notes)) return "";
        String[] lines = notes.split("\\r?\\n");
        for (String line : lines) {
            String trimmed = line.replaceAll("^[#*\\->\\s`]+", "").trim();
            if (trimmed.length() > 6) {
                return trimmed;
            }
        }
        return "";
    }
}
