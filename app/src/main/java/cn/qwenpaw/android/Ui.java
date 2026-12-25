package cn.qwenpaw.android;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import androidx.core.graphics.PathParser;
import com.google.android.material.button.MaterialButton;

/** Shared visual tokens and small native components. All dimensions below are dp. */
final class Ui {
    // Cool neutral surfaces with a single blue brand accent (buttons, icons, links).
    // These are mutable so a theme switch can repaint the whole app in one call: every screen
    // references Ui.INK / Ui.BG etc., so updating the tokens here reaches hundreds of call sites
    // without touching each one. Do NOT treat them as compile-time constants.
    /** One medium face for the whole UI; created lazily so JVM unit tests never touch Android graphics. */
    private static Typeface medium;
    static Typeface medium(){if(medium==null)medium=Typeface.create("sans-serif-medium",Typeface.NORMAL);return medium;}
    static int INK=0xff1b1f24, MUTED=0xff6b7280, ACCENT=0xff2563eb, BG=0xfff9f9f9,
        LINE=0xffe5e7eb, HAIRLINE=0xfff3f4f5, SOFT=0xfff3f4f6, TINT=0xffeaf1fe, WHITE=Color.WHITE, DANGER=0xffb14940,
        CHIP_BG=0xffeceef2, CODE_BG=0xffe9ebef, CODE_LINE=0xffd7dbe2;
    // Status colours exist only here. Every screen draws from these, so one state cannot end up
    // rendered in two different reds the way it did when the literals were copied between files.
    static int WARNING=0xffb45309, SUCCESS=0xff1f7a52,
        DANGER_BG=0xfffbeeed, DANGER_LINE=0xfff0cfcc,
        WARNING_BG=0xfffdf3e3, WARNING_LINE=0xffebe1c9,
        SUCCESS_BG=0xffe6f2ec;
    /** Surface used as a card/panel background: white in light, elevated slate in dark. */
    static int SURFACE=Color.WHITE, SURFACE_ALT=0xfff7f8fa;
    private static boolean dark;
    private static AppPrefs prefs;

    /** Binds the app-wide preferences once; themes and fonts read from here on every render. */
    static void bind(AppPrefs value){prefs=value;applyTheme();}
    static boolean dark(){return dark;}
    static AppPrefs prefs(){return prefs;}

    /**
     * Repaints the token palette for the current theme. Kept deliberately explicit: the dark
     * values are hand-picked cool neutrals, not an automatic inversion, so contrast stays legible.
     */
    static void applyTheme(){applyTheme(contextRes()==null?null:contextRes().getConfiguration());}
    static void applyTheme(android.content.res.Configuration config){
        // In FOLLOW mode the framework picks light/dark from the resolved configuration, so the
        // code-drawn tokens must follow it too - otherwise XML is dark while our views stay light
        // (or vice versa). Accept the incoming Configuration so Application.onConfigurationChanged
        // can refresh tokens before a recreated Activity runs onCreate.
        int explicit=prefs==null?AppPrefs.THEME_FOLLOW:prefs.theme();
        boolean systemNight=config!=null && (config.uiMode
            & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
            == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        dark=AppPrefs.resolveDark(explicit,systemNight);
        if(prefs!=null) ACCENT=prefs.accentColor();
        if(dark){
            INK=0xffe6e9ef; MUTED=0xff9aa5b5; BG=0xff11151a;
            LINE=0xff2b333e; SOFT=0xff1b222b; TINT=0xff16263c;
            CHIP_BG=0xff252d37; CODE_BG=0xff222a34; CODE_LINE=0xff3b4654;
            WHITE=0xff1a2029; SURFACE=0xff1a2029; SURFACE_ALT=0xff222a34;
            DANGER=0xffef8a82; WARNING=0xffe0a458; SUCCESS=0xff5fbf92;
            DANGER_BG=0xff2a1b1c; DANGER_LINE=0xff59312f;
            WARNING_BG=0xff2a2419; WARNING_LINE=0xff594a2c;
            SUCCESS_BG=0xff172a22;
        }else{
            INK=0xff1b1f24; MUTED=0xff6b7280; BG=0xfff9f9f9;
            LINE=0xffe5e7eb; SOFT=0xfff3f4f6; TINT=0xffeaf1fe;
            CHIP_BG=0xffeceef2; CODE_BG=0xffe9ebef; CODE_LINE=0xffd7dbe2;
            WHITE=Color.WHITE; SURFACE=Color.WHITE; SURFACE_ALT=0xfff7f8fa;
            DANGER=0xffb14940; WARNING=0xffb45309; SUCCESS=0xff1f7a52;
            DANGER_BG=0xfffbeeed; DANGER_LINE=0xfff0cfcc;
            WARNING_BG=0xfffdf3e3; WARNING_LINE=0xffebe1c9;
            SUCCESS_BG=0xffe6f2ec;
        }
        // Barely-there splitter between conversation rows: close enough to the page colour that it
        // only reads as a soft edge unless you look for it.
        HAIRLINE=mixColor(BG,LINE,0.28f);
        // Accent-tinted surfaces follow the chosen theme colour instead of staying blue.
        if(prefs!=null){
            int accent=prefs.accentColor();
            if(dark&&relativeLuminance(accent)<0.05) accent=0xffe4e8ee; // black accents need to stay visible on dark surfaces
            ACCENT=accent;
            TINT=mixColor(dark?BG:0xffffffff,accent,dark?0.20f:0.10f);
        }
        // MainActivity's short aliases are used in 120+ places and by other views; keep them live.
        MainActivity.syncTokens();
    }

    private static int mixColor(int base,int overlay,float amount){
        int br=(base>>16)&255,bg=(base>>8)&255,bb=base&255;
        int or=(overlay>>16)&255,og=(overlay>>8)&255,ob=overlay&255;
        int r=Math.round(br+(or-br)*amount),g=Math.round(bg+(og-bg)*amount),b=Math.round(bb+(ob-bb)*amount);
        return 0xff000000|(r<<16)|(g<<8)|b;
    }
    private static android.content.res.Resources contextRes(){
        return prefs==null||prefs.context()==null?null:prefs.context().getResources();
    }

    final Context context;
    Ui(Context context){this.context=context;}
    int dp(float value){return Math.round(value*context.getResources().getDisplayMetrics().density);}
    LinearLayout column(){LinearLayout v=new LinearLayout(context);v.setOrientation(LinearLayout.VERTICAL);return v;}
    LinearLayout row(){LinearLayout v=new LinearLayout(context);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    /** Page/card loading placeholder: a spinner centred across the available width. */
    LinearLayout loading(int sizeDp){return loadingBox(sizeDp,24);}
    /** Compact loading row for dialogs, panels and inline slots. */
    LinearLayout loadingInline(int sizeDp){return loadingBox(sizeDp,10);}
    private LinearLayout loadingBox(int sizeDp,int padVDp){
        LinearLayout box=column();box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0,dp(padVDp),0,dp(padVDp));
        box.addView(new SpinRing(context,ACCENT),new LinearLayout.LayoutParams(dp(sizeDp),dp(sizeDp)));
        box.setContentDescription("正在加载");
        box.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        return box;
    }
    /** Spinner centred in both axes, for FrameLayout empty/overlay slots. */
    FrameLayout loadingOverlay(int sizeDp){
        FrameLayout box=new FrameLayout(context);
        box.addView(new SpinRing(context,ACCENT),new FrameLayout.LayoutParams(dp(sizeDp),dp(sizeDp),Gravity.CENTER));
        box.setContentDescription("正在加载");
        return box;
    }
    /** Motion tokens: screens swap in place, so they must share one duration and one curve. */
    static final int DUR_PAGE=190;
    static final float EASE_PAGE_DECEL=1.6f;

    /**
     * One type scale: 11 / 12 / 14 / 16 / 20 / 24 / 28. Call sites keep the design sizes they were
     * written with; this table is the single place that decides what the screen shows.
     *
     * <p>It replaces the old {@code size * 0.9f} fudge, which made every declared number wrong by
     * exactly 10%. Rendered sizes move at most ~1.4sp against the previous build, so the compact
     * feel survives while the numbers on screen finally match the numbers in code.
     */
    static float ramp(int size){
        float base;
        if(size<=11) base=11f;
        else if(size<=13) base=12f;
        else if(size<=15) base=14f;
        else if(size<=18) base=16f;
        else if(size<=22) base=20f;
        else if(size<=27) base=24f;
        else base=28f;
        float scale=prefs==null?1f:prefs.fontScale();
        // "Follow system" reads the system font scale so the app matches the OS setting.
        if(prefs!=null&&prefs.fontIndex()==0){
            scale=Math.max(0.85f,Math.min(1.3f,android.content.res.Resources.getSystem().getConfiguration().fontScale));
        }
        return Math.round(base*scale*10)/10f;
    }

    TextView text(String s,int size,int color){TextView t=new TextView(context);t.setText(s);t.setTextSize(ramp(size));t.setTextColor(color);t.setIncludeFontPadding(false);t.setFontFeatureSettings("kern");return t;}
    /**
     * Dropdown rows for a Spinner. The platform item is 16sp with tall insets, which reads as a
     * different app next to our 11-14sp text; the closed field still uses the caller's getView.
     */
    ArrayAdapter<String> menuAdapter(java.util.List<String> items){
        return new ArrayAdapter<String>(context,android.R.layout.simple_spinner_item,items){
            @Override public View getDropDownView(int position,View convert,ViewGroup parent){
                TextView t=new TextView(getContext());t.setText(getItem(position));t.setTextSize(14);
                t.setTextColor(INK);t.setIncludeFontPadding(false);
                t.setPadding(dp(16),dp(13),dp(16),dp(13));return t;
            }
        };
    }
    /** Spinner adapter for form fields: 14sp in both the closed field and the dropdown. */
    ArrayAdapter<String> fieldAdapter(java.util.List<String> items){
        return new ArrayAdapter<String>(context,android.R.layout.simple_spinner_item,items){
            private TextView style(View convert){
                TextView t=convert instanceof TextView tv?tv:new TextView(getContext());
                t.setTextSize(14);t.setTextColor(INK);t.setIncludeFontPadding(false);
                t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);return t;
            }
            @Override public View getView(int position,View convert,ViewGroup parent){
                TextView t=style(convert);t.setText(getItem(position));return t;
            }
            @Override public View getDropDownView(int position,View convert,ViewGroup parent){
                TextView t=style(convert);t.setText(getItem(position));
                t.setPadding(dp(16),dp(13),dp(16),dp(13));return t;
            }
        };
    }
    TextView heading(String s,int size){TextView t=text(s,size,INK);t.setTypeface(medium());return t;}
    GradientDrawable shape(int color,int radius,int border){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(border!=0)d.setStroke(dp(1),border);return d;}
    /** Rounded on top only: for panels that sit flush against the bottom edge of the screen. */
    GradientDrawable shapeTop(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);float r=dp(radius);d.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});return d;}
    /**
     * Spacing scale, separate from dp() on purpose: "compact" tightens gutters and card padding
     * but must never shrink 44/48dp touch targets or icon sizes.
     */
    float spacing(float value){return prefs!=null&&prefs.dense()?value*0.75f:value;}
    void gap(LinearLayout parent,int height){parent.addView(new View(context),new LinearLayout.LayoutParams(1,dp(spacing(height))));}
    void padding(View v,int h,int vertical){v.setPadding(dp(spacing(h)),dp(spacing(vertical)),dp(spacing(h)),dp(spacing(vertical)));}
    ImageView icon(String name,int color,int size){ImageView v=new ImageView(context);v.setImageDrawable(new Glyph(name,color));v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);v.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));return v;}
    /**
     * Compact pill for a row header: 34dp painted inside a 48dp touch target, same trick as the
     * composer chips. Gives each card one clear anchor instead of a stack of equal buttons.
     */
    MaterialButton compactPill(String label,int background,int foreground,View.OnClickListener click){
        MaterialButton b=button(label,null,false,click);
        b.setCornerRadius(dp(14));b.setPadding(dp(10),0,dp(10),0);
        b.setInsetTop(dp(11));b.setInsetBottom(dp(11));
        b.setTextSize(11);tone(b,background,foreground);return b;
    }

    /**
     * Secondary action: outlined, not filled. Pages used to give every action the same grey pill,
     * so nothing on screen carried emphasis. Filled accent is now reserved for one primary per page.
     */
    MaterialButton outlineButton(String label,String icon,View.OnClickListener click){
        MaterialButton b=button(label,icon,false,click);
        b.setBackgroundTintList(ColorStateList.valueOf(SURFACE));
        b.setStrokeWidth(dp(1));b.setStrokeColor(ColorStateList.valueOf(LINE));
        b.setTextColor(INK);return b;
    }
    MaterialButton button(String label,String icon,boolean filled,View.OnClickListener click){
        MaterialButton b=new MaterialButton(context,null,com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(label);b.setAllCaps(false);b.setTextSize(12);b.setLetterSpacing(0);b.setTypeface(medium());
        b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));
        b.setInsetTop(dp(4));b.setInsetBottom(dp(4));b.setCornerRadius(dp(20));b.setStrokeWidth(0);b.setElevation(0);b.setStateListAnimator(null);
        b.setPadding(dp(12),0,dp(12),0);tone(b,filled?ACCENT:SOFT,filled?WHITE:INK);
        if(icon!=null){b.setIcon(new Glyph(icon,filled?WHITE:INK));b.setIconSize(dp(18));b.setIconPadding(dp(6));b.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);}
        b.setOnClickListener(click);return b;
    }
    /** Pick black or white text on the accent so the label stays WCAG AA legible. */
    static int onAccent(){
        return relativeLuminance(ACCENT)>0.22 ? 0xff11151a : 0xffffffff;
    }
    private static double relativeLuminance(int color){
        double[] v=new double[3];
        for(int i=0;i<3;i++){
            double c=((color>>(16-8*i))&255)/255.0;
            v[i]=c<=0.03928?c/12.92:Math.pow((c+0.055)/1.055,2.4);
        }
        return 0.2126*v[0]+0.7152*v[1]+0.0722*v[2];
    }

    void tone(MaterialButton b,int background,int foreground){
        b.setBackgroundTintList(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{SOFT,background}));
        ColorStateList fg=new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{0xffa6afa8,foreground});
        b.setTextColor(fg);b.setIconTint(fg);b.setRippleColor(ColorStateList.valueOf(0x18326450));
    }
    MaterialButton iconButton(String label,String icon,View.OnClickListener click){
        MaterialButton b=button("",icon,false,click);tone(b,Color.TRANSPARENT,INK);b.setContentDescription(label);
        b.setIconSize(dp(18));b.setIconPadding(0);b.setPadding(dp(12),0,dp(12),0);b.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));return b;
    }
    /**
     * Quiet text action. Bulk operations ("全部启用") sat as full-size grey buttons and outweighed
     * the content they act on; as links they stay reachable without competing for attention.
     */
    TextView link(String label,int color,View.OnClickListener click){
        TextView t=text(label,12,color);
        t.setTypeface(medium());
        t.setPadding(dp(8),dp(12),dp(8),dp(12));
        t.setClickable(true);t.setFocusable(true);t.setContentDescription(label);
        t.setOnClickListener(click);
        return t;
    }

    MaterialButton chip(String label,String icon,View.OnClickListener click){MaterialButton b=button(label,icon,false,click);b.setTextSize(11);b.setSingleLine(true);b.setEllipsize(android.text.TextUtils.TruncateAt.END);b.setPadding(dp(10),0,dp(10),0);return b;}
    /**
     * Mid-tone pill used by the mode row, so Loop / model / approval all look the same.
     *
     * <p>The pill is painted 26dp tall inside a 48dp touch target. MaterialButton's insets shrink
     * only the background, so 11dp above and below stays tappable while the row looks exactly as it
     * did before. These three controls are pressed every turn and were the smallest targets in the
     * app.
     */
    MaterialButton modeChip(String label,String icon,View.OnClickListener click){
        MaterialButton b=chip(label,icon,click);b.setCornerRadius(dp(17));b.setPadding(dp(12),0,dp(12),0);
        b.setInsetTop(dp(11));b.setInsetBottom(dp(11));
        b.setIconSize(dp(15));b.setIconPadding(dp(5));tone(b,CHIP_BG,INK);return b;
    }
    void gapRow(LinearLayout parent,int width){parent.addView(new View(context),new LinearLayout.LayoutParams(dp(width),1));}
    /** Circular action button with a hairline border, for non-header actions. */
    MaterialButton circleButton(String label,String icon,boolean accent,View.OnClickListener click){
        MaterialButton b=button("",icon,accent,click);
        b.setPadding(0,0,0,0);b.setIconSize(dp(20));b.setIconPadding(0);b.setCornerRadius(dp(24));
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));
        if(accent)tone(b,ACCENT,onAccent());else{tone(b,SURFACE,INK);b.setStrokeWidth(dp(1));b.setStrokeColor(ColorStateList.valueOf(LINE));}
        b.setContentDescription(label);return b;
    }
    /**
     * Flat, borderless 40dp circular button for the five header actions. A plain FrameLayout is
     * used instead of MaterialButton: MaterialButton's background/insets kept forcing a non-square
     * measured size, which showed up as a clipped oval even when both dimensions were 40dp.
     */
    View topCircleButton(String label,String icon,View.OnClickListener click){
        return topCircleButton(label,icon,false,click);
    }
    View topCircleButton(String label,String icon,boolean accent,View.OnClickListener click){
        return topCircleButton(label,icon,accent,40,18,click);
    }
    View topCircleButton(String label,String icon,boolean accent,int size,int iconSize,View.OnClickListener click){
        FrameLayout box=new FrameLayout(context);
        int fill=accent?ACCENT:SURFACE,glyph=accent?onAccent():ACCENT;
        box.setBackground(shape(fill,size/2,0));
        box.setForeground(new RippleDrawable(ColorStateList.valueOf(0x15216653),null,shape(fill,size/2,0)));
        box.setElevation(dp(3));box.setStateListAnimator(null);
        if(android.os.Build.VERSION.SDK_INT>=28){
            box.setOutlineAmbientShadowColor(0x26000000);box.setOutlineSpotShadowColor(0x26000000);
        }
        box.setClickable(true);box.setFocusable(true);
        box.setContentDescription(label);box.setOnClickListener(click);
        ImageView image=icon(icon,glyph,iconSize);
        box.addView(image,new FrameLayout.LayoutParams(dp(iconSize),dp(iconSize),Gravity.CENTER));
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));
        return box;
    }
    /** The one back button every secondary screen uses, matching the conversation header. */
    View backButton(String label,View.OnClickListener click){
        return topCircleButton(label,"back",click);
    }
    /** Qoder-like soft pill: white/tinted fill, no border, small shadow. */
    MaterialButton softPill(String label,int background,int foreground,View.OnClickListener click){
        MaterialButton b=compactPill(label,background,foreground,click);
        b.setStrokeWidth(0);b.setElevation(dp(2));b.setStateListAnimator(null);return b;
    }

    /** Fully rounded selector pill: filled accent when current, white with a hairline otherwise. */
    MaterialButton pill(String label,String icon,boolean selected,View.OnClickListener click){
        MaterialButton b=button(label,icon,selected,click);b.setTextSize(12);b.setSingleLine(true);
        // MaterialButton insets its background by 4dp for elevation, so a 46dp pill painted only
        // 38dp tall and looked shorter than the adjacent search field. Let the shape fill the view.
        b.setInsetTop(0);b.setInsetBottom(0);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);b.setCornerRadius(dp(16));b.setPadding(dp(11),0,dp(11),0);
        b.setIconSize(dp(14));b.setIconPadding(dp(5));
        if(selected){tone(b,TINT,ACCENT);b.setStrokeWidth(dp(1));b.setStrokeColor(ColorStateList.valueOf(ACCENT));}
        else{tone(b,SURFACE,INK);b.setStrokeWidth(dp(1));b.setStrokeColor(ColorStateList.valueOf(LINE));}
        b.setLayoutParams(new LinearLayout.LayoutParams(-2,dp(32)));return b;
    }
    /**
     * Borderless agent switcher in the home header: plain label with a chevron on the trailing
     * side, like Qoder CN. The old bordered pill read as a second "tab" next to 全部/已归档 and
     * competed with them; a text trigger keeps the header calm and clearly opens a menu.
     */
    TextView agentSwitcher(String label,View.OnClickListener click){
        // A TextView, not a MaterialButton: MaterialButton's icon gravity refused to place the
        // chevron after the label in this style, leaving it on the wrong side. A trailing compound
        // drawable puts "Name ⌄" exactly like Qoder CN and stays under our control.
        TextView t=heading(label,16);
        t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_VERTICAL);
        Glyph chevron=new Glyph("chevronDown",INK);
        chevron.setBounds(0,0,dp(18),dp(18));
        t.setCompoundDrawables(null,null,chevron,null);
        t.setCompoundDrawablePadding(dp(4));
        t.setPadding(dp(8),0,dp(6),0);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x15216653),null,shape(SURFACE,12,0)));
        t.setClickable(true);t.setFocusable(true);
        t.setOnClickListener(click);
        t.setLayoutParams(new LinearLayout.LayoutParams(-2,dp(44)));
        return t;
    }
    Drawable ripple(int color,int radius){return new RippleDrawable(ColorStateList.valueOf(0x15216653),shape(color,radius,0),shape(SURFACE,radius,0));}

    static final class UsageRing extends Drawable {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);private final double percent;private final int color;
        UsageRing(double percent,int color){this.percent=percent;this.color=color;}
        @Override public void draw(Canvas canvas){Rect b=getBounds();float width=Math.min(b.width(),b.height())/10f;RectF arc=new RectF(b.left+width,b.top+width,b.right-width,b.bottom-width);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(width);paint.setColor(LINE);canvas.drawOval(arc,paint);paint.setStrokeCap(Paint.Cap.ROUND);paint.setColor(color);canvas.drawArc(arc,-90,percent<0?40:(float)(percent*3.6),false,paint);}
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
        @Override public void setColorFilter(ColorFilter filter){}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        @Override public int getIntrinsicWidth(){return 24;}
        @Override public int getIntrinsicHeight(){return 24;}
    }

    /** Ring shows context usage; the number inside shows the cache hit rate. */
    static final class UsageBadge extends Drawable {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arc=new RectF();
        private final Paint.FontMetrics fm=new Paint.FontMetrics();
        private double usage;private int cache;private boolean known;
        UsageBadge(double usage,int cache,boolean known){set(usage,cache,known);}
        void set(double usage,int cache,boolean known){this.usage=usage;this.cache=cache;this.known=known;invalidateSelf();}
        @Override public void draw(Canvas canvas){
            Rect b=getBounds();float side=Math.min(b.width(),b.height());float stroke=side/9f;
            arc.set(b.left+stroke/2,b.top+stroke/2,b.left+side-stroke/2,b.top+side-stroke/2);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(stroke);paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(LINE);canvas.drawArc(arc,0,360,false,paint);
            int tone=usage>=90?DANGER:usage>=75?WARNING:SUCCESS;
            paint.setColor(tone);canvas.drawArc(arc,-90,(float)(Math.max(0,Math.min(100,usage))*3.6),false,paint);
            // Filled disc behind the number keeps it legible over the ring stroke.
            paint.setStyle(Paint.Style.FILL);paint.setColor(SUCCESS_BG);
            canvas.drawCircle(b.left+side/2,b.top+side/2,side*0.30f,paint);
            paint.setColor(tone);paint.setTextAlign(Paint.Align.CENTER);paint.setTypeface(medium());
            paint.setTextSize(side*0.42f);
            String label=known&&cache>=0?String.valueOf(cache):"—";
            paint.getFontMetrics(fm);
            canvas.drawText(label,b.left+side/2,b.top+side/2-(fm.ascent+fm.descent)/2,paint);
        }
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
        @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        @Override public int getIntrinsicWidth(){return 24;}@Override public int getIntrinsicHeight(){return 24;}
    }

    /** Step rail: grey track across the full width, accent fill up to the handle, one dot per stop. */
    static final class StepRail extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private int count=2,index=0;
        StepRail(Context context){super(context);}
        void setSteps(int count,int index){this.count=Math.max(2,count);this.index=Math.max(0,Math.min(this.count-1,index));invalidate();}
        int stepIndex(){return index;}
        private int d(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
        /** x of the stop at position i, in view coordinates. */
        float stopX(int i){float pad=d(8)+d(11);return pad+(getWidth()-pad*2)*(count<=1?0f:i/(float)(count-1));}
        @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),d(40));}
        @Override protected void onDraw(Canvas canvas){
            float midY=getHeight()/2f,track=d(12),radius=track/2f;
            float left=d(8)+d(11),right=getWidth()-d(8)-d(11);
            float fraction=count<=1?0f:index/(float)(count-1);
            float handleX=left+(right-left)*fraction;
            paint.setStyle(Paint.Style.FILL);paint.setColor(dark?0xff2b333e:0xffe8eaed);
            canvas.drawRoundRect(left-d(4),midY-radius,right+d(4),midY+radius,radius,radius,paint);
            paint.setColor(ACCENT);
            if(handleX>left)canvas.drawRoundRect(left-d(4),midY-radius,handleX,midY+radius,radius,radius,paint);
            // Every stop stays visible; only its tint flips across the handle so the scale reads at a glance.
            for(int i=0;i<count;i++){
                float x=stopX(i);
                if(x>handleX-d(2)&&x<handleX+d(2))continue;
                paint.setColor(x<handleX?(dark?0x99ffffff:0x8cffffff):(dark?0xff5a6472:0xffb7bec7));
                canvas.drawCircle(x,midY,d(2f),paint);
            }
            // Handle: white disc with a hairline ring so it reads against both the filled and empty track.
            paint.setStyle(Paint.Style.FILL);paint.setColor(dark?0xffe6e9ef:0xffffffff);
            canvas.drawCircle(handleX,midY,d(11),paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(d(1.5f));paint.setColor(dark?0xff11151a:0xffe3e6ea);
            canvas.drawCircle(handleX,midY,d(11),paint);
        }
    }

    /**
     * White rounded card with a soft shadow and hairline stroke, drawn by hand so Material 3's
     * surface tonal tint (which turned the floating model panel lavender) never applies.
     */
    static final class CardBackground extends Drawable {
        private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float radius,elevation,inset;
        CardBackground(float radius,float elevation,float inset){
            this.radius=radius;this.elevation=elevation;this.inset=inset;
            fill.setStyle(Paint.Style.FILL);fill.setColor(SURFACE);
            stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(Math.max(1f,inset*0.07f));stroke.setColor(LINE);
        }
        @Override public void draw(Canvas canvas){
            Rect b=getBounds();
            RectF rect=new RectF(b.left+inset,b.top+inset,b.right-inset,b.bottom-inset);
            // Two passes: a tight dark edge for definition, then a wide soft halo for lift.
            fill.setShadowLayer(elevation*0.55f,0,elevation*0.18f,dark?0x00000000:0x33101828);
            canvas.drawRoundRect(rect,radius,radius,fill);
            fill.setShadowLayer(elevation*1.7f,0,elevation*0.6f,dark?0x00000000:0x1f101828);
            canvas.drawRoundRect(rect,radius,radius,fill);
            fill.clearShadowLayer();
            canvas.drawRoundRect(rect,radius,radius,stroke);
        }
        int contentInset(){return Math.round(inset);}
        @Override public void setAlpha(int alpha){fill.setAlpha(alpha);}
        @Override public void setColorFilter(ColorFilter filter){fill.setColorFilter(filter);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }

    /** Consistent 24-unit outline icons, independent of system fonts or emoji glyphs. */
    static final class Glyph extends Drawable {
        private static final java.util.Map<String,Path> PATHS=new java.util.HashMap<>();
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);private final Path path;private int color;
        Glyph(String name,int color){this.color=color;path=PATHS.computeIfAbsent(name,key->PathParser.createPathFromPathData(pathData(key)));}
        private static String pathData(String name){return switch(name){
            case "menu"->"M4,7H20 M4,12H15 M4,17H20";
            case "command"->"M8,3Q3,3 3,8Q3,11 8,11H16Q21,11 21,8Q21,3 16,3V16Q16,21 19,21Q24,21 21,16Q21,13 16,13H8Q3,13 3,16Q3,21 8,21Z";
            case "compress"->"M4,4L10,10 M4,10H10V4 M20,20L14,14 M14,20V14H20";
            case "ban"->"M12,3a9,9 0,1 0,0.01,0 M6,6L18,18";
            case "warning"->"M12,3L22,21H2Z M12,9V14 M12,17H12.1";
            case "new"->"M12,4H6Q4,4 4,6V18Q4,20 6,20H18Q20,20 20,18V12 M16,3V11 M12,7H20";
            case "more"->"M5,12h0.1 M12,12h0.1 M19,12h0.1";
            case "arrow"->"M12,19V5 M6,11L12,5L18,11";
            case "down"->"M12,5V19 M6,13L12,19L18,13";
            // Tool group glyphs, mirroring the console's per-tool icon table.
            case "tool"->"M14,4L18,8L9,17L5,19L6,15Z M13,5L17,9";
            case "branch"->"M7,5A2.5,2.5 0 1,0 7,10A2.5,2.5 0 1,0 7,5 M7,10V19 M7,14H12A5,5 0 0,0 17,9V8 M17,3A2.5,2.5 0 1,0 17,8A2.5,2.5 0 1,0 17,3";
            case "fork"->"M8,4A2,2 0 1,0 8,8A2,2 0 1,0 8,4 M16,4A2,2 0 1,0 16,8A2,2 0 1,0 16,4 M12,17A2,2 0 1,0 12,21A2,2 0 1,0 12,17 M8,8V10Q8,13 12,13 M16,8V10Q16,13 12,13 M12,13V17";
            case "history"->"M11,6H20 M11,12H20 M11,18H20 M4,8L8,11L4,14Z";
            case "archive"->"M3,7H21V11H3Z M5,11V20H19V11 M9,14H15";
            case "filePlus"->"M13,3H5V21H19V9Z M13,3V9H19 M9,15H15 M12,12V18";
            case "desktop"->"M3,5H21V16H3Z M9,20H15 M12,16V20";
            case "link"->"M10,14a4,4 0,0 0,6,0l2.5-2.5a4,4 0,0 0-6-6L11,7 M14,10a4,4 0,0 0-6,0L5.5,12.5a4,4 0,0 0,6,6L13,17";
            case "agent"->"M12,4a3,3 0,1 0,0.01,0 M6,21V15Q6,11 12,11Q18,11 18,15V21 M9,15H9.1 M15,15H15.1";
            case "move"->"M5,12H19 M12,5V19 M9,8L12,5L15,8 M9,16L12,19L15,16";
            case "question"->"M12,3a9,9 0,1 0,0.01,0 M9.5,9.5Q9.5,7 12,7Q14.5,7 14.5,9Q14.5,10.5 13,11.5Q12,12.2 12,13.5 M12,16.5H12.1";
            case "chevron"->"M8,10L12,14L16,10";
            case "chevronUp"->"M8,14L12,10L16,14";
            case "chevronDown"->"M6,9L12,15L18,9";
            case "pin"->"M9,3H15L14,9L18,13V15H6V13L10,9Z M12,15V21";
            case "back"->"M15,5L8,12L15,19";
            case "plug"->"M9,3v6M15,3v6M7,9h10v2a5,5 0 0 1-10 0zM12,16v5";
            case "right"->"M9,5L16,12L9,19";
            case "plus"->"M12,5V19 M5,12H19";
            case "close"->"M6,6L18,18 M18,6L6,18";
            case "stop"->"M7,7H17V17H7Z";
            case "attach"->"M9,15L16,8Q18,6 16,4Q14,2 12,4L5,11Q1,15 5,19Q9,23 13,19L21,11 M8,12L14,6";
            case "eye"->"M2,12Q12,0 22,12Q12,24 2,12Z M12,9a3,3 0,1 0,0.01,0";
            case "chat"->"M5,4H19Q21,4 21,6V16Q21,18 19,18H9L4,21V18Q2,18 2,16V7Q2,4 5,4Z M7,9H16 M7,13H13";
            case "spark"->"M12,3L14.5,9.5L21,12L14.5,14.5L12,21L9.5,14.5L3,12L9.5,9.5Z";
            case "paw"->"M7,15Q12,9 17,15Q23,23 15,20Q12,19 9,20Q1,23 7,15Z M5,8a1.8,2.5 0,1 0,0.1,0 M10,4a1.7,2.5 0,1 0,0.1,0 M16,4a1.7,2.5 0,1 0,0.1,0 M21,8a1.8,2.5 0,1 0,0.1,0";
            case "robot"->"M6,8H18V17H6Z M12,8V5 M12,3.8a1,1 0 1 1 0.01,0 M9,12.5a0.7,0.7 0 1 1 0.01,0 M15,12.5a0.7,0.7 0 1 1 0.01,0 M3.5,11H6 M18,11H20.5 M9,17V19.5 M15,17V19.5";
            case "inbox"->"M3,6H21V18H3Z M3.5,6.5L12,13L20.5,6.5";
            case "bell"->"M12,3Q8,3 8,8V12L6,15.5H18L16,12V8Q16,3 12,3Z M10,17.5Q10,20 12,20Q14,20 14,17.5Z";
            case "shield"->"M12,3L20,6V12Q20,18 12,22Q4,18 4,12V6Z M8,12L11,15L16,9";
            case "check"->"M5,12L10,17L20,6";
            case "loop"->"M4,10Q5,4 12,4Q17,4 20,8 M20,3V8H15 M20,14Q19,20 12,20Q7,20 4,16 M4,21V16H9";
            // Loop modes each get their own glyph so the list reads as four distinct choices.
            case "loopDefault"->"M12,6a6,6 0,1 0,0.01,0 M12,9.5a2.5,2.5 0,1 0,0.01,0";
            case "loopMission"->"M13,3Q19,5 21,11L13,19L9,15Z M13,3L9,15 M5,19L9,15 M5,19Q4,21 6,21";
            case "loopGoal"->"M12,4a8,8 0,1 0,0.01,0 M12,8a4,4 0,1 0,0.01,0 M12,11a1,1 0,1 0,0.01,0";
            case "loopAdvisor"->"M4,9H20V19Q20,21 18,21H6Q4,21 4,19Z M9,9V6Q9,3 12,3Q15,3 15,6V9 M4,14H20 M10,14V16H14V14";
            // Capability glyphs mirroring the web console's tag icons.
            case "gift"->"M4,11H20V21H4Z M2,7H22V11H2Z M12,7V21 M12,7Q8,7 8,4.5Q8,2.5 10,2.5Q12,2.5 12,7 M12,7Q16,7 16,4.5Q16,2.5 14,2.5Q12,2.5 12,7";
            case "card"->"M2,6H22V18H2Z M2,10H22";
            case "unknown"->"M12,3a9,9 0,1 0,0.01,0 M9.5,9.5Q9.5,7 12,7Q14.5,7 14.5,9Q14.5,10.5 13,11.5Q12,12.2 12,13.5 M12,16.5H12.1";
            case "vision"->"M2,12Q12,3 22,12Q12,21 2,12Z M12,9a3,3 0,1 0,0.01,0";
            case "text"->"M3,6H21V18H3Z M7,11H17 M7,14.5H13";
            case "video"->"M3,6H15V18H3Z M15,10L21,7V17L15,14";
            case "audio"->"M4,10V14 M8,7V17 M12,4V20 M16,8V16 M20,10V14";
            case "image"->"M3,5H21V19H3Z M3,15L9,10L14,15L17,12.5L21,16 M15.5,8a1.2,1.2 0,1 0,0.01,0";
            case "rotate"->"M4,12a8,8 0,1 0,2.5-5.8 M4,4V9H9";
            case "file"->"M13,3H5V21H19V9Z M13,3V9H19 M8,13H16 M8,17H13";
            case "copy"->"M9,8H20V21H9Z M5,16H3V3H14V5";
            case "share"->"M12,16V3 M7,8L12,3L17,8 M6,13H4V21H20V13H18";
            case "download"->"M12,3V16 M7,11L12,16L17,11 M4,17V21H20V17";
            case "search"->"M10,3a7,7 0,1 0,0.01,0 M15,15L21,21";
            case "folder"->"M3,6H9L11,8H21V20H3Z";
            case "clock"->"M12,3a9,9 0,1 0,0.01,0 M12,7V12L16,14";
            case "expand"->"M4,9V4H9 M15,4H20V9 M20,15V20H15 M9,20H4V15";
            case "server"->"M4,3H20V10H4Z M4,14H20V21H4Z M7,6.5H7.1 M7,17.5H7.1 M15,6.5H17 M15,17.5H17";
            case "settings"->"M4,6H20 M4,12H20 M4,18H20 M8,3V9 M16,9V15 M10,15V21";
            case "edit"->"M4,20L4,16L16,4L20,8L8,20H4Z M14,6L18,10";
            case "gear"->"M12,8a4,4 0,1 0,0.01,0 M19.4,15a1.6,1.6 0,0 0,0.3 1.8l0.1,0.1l-2.2,2.2l-0.1,-0.1a1.6,1.6 0,0 0,-1.8,-0.3l-0.1,0.1a1.6,1.6 0,0 0,-1 1.5V21h-3.1v-0.2a1.6,1.6 0,0 0,-1,-1.5l-0.1,-0.1a1.6,1.6 0,0 0,-1.8,0.3l-0.1,0.1L4.2,17l0.1,-0.1a1.6,1.6 0,0 0,0.3,-1.8l-0.1,-0.1a1.6,1.6 0,0 0,-1.5,-1H3v-3.1h0.2a1.6,1.6 0,0 0,1.5,-1l0.1,-0.1a1.6,1.6 0,0 0,-0.3,-1.8L4.2,7l2.2,-2.2l0.1,0.1a1.6,1.6 0,0 0,1.8,0.3l0.1,-0.1a1.6,1.6 0,0 0,1,-1.5V3h3.1v0.2a1.6,1.6 0,0 0,1,1.5l0.1,0.1a1.6,1.6 0,0 0,1.8,-0.3L19.8,7l-0.1,0.1a1.6,1.6 0,0 0,-0.3,1.8l0.1,0.1a1.6,1.6 0,0 0,1.5,1H21v3.1h-0.2a1.6,1.6 0,0 0,-1.4,1Z";
            default->"M12,3L21,12L12,21L3,12Z";
        };}
        {paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2.45f);}
        @Override public void draw(Canvas canvas){canvas.save();Rect b=getBounds();canvas.translate(b.left,b.top);canvas.scale(b.width()/24f,b.height()/24f);paint.setColor(color);canvas.drawPath(path,paint);canvas.restore();}
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
        @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        @Override public int getIntrinsicWidth(){return 24;}@Override public int getIntrinsicHeight(){return 24;}
    }
}
