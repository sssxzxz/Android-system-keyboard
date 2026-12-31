package com.sssxzxz.productkeyboard;

import android.inputmethodservice.InputMethodService;
import android.content.ClipData;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;

public class ProductIme extends InputMethodService {
    private Preferences prefs;
    private LinearLayout root;
    private FrameLayout host;
    private float unit = 1f;
    private HorizontalScrollView modelBar;
    private LinearLayout modelItems;
    private final List<Button> modelPool = new ArrayList<>();
    private ModelMatcher.Index modelCatalog = ModelMatcher.Index.EMPTY;
    private int catalogRequest;
    private KeyboardGrid keyGrid;
    /** Settings that change key faces or geometry set this; otherwise the built keyboard is reused. */
    private boolean keyboardDirty = true;
    private int builtWidth, builtHeight, builtDensity;
    private boolean inputActive;
    private static final int SELECTION_UNKNOWN = 0, SELECTION_NONE = 1, SELECTION_RANGE = 2;
    /** Last selection reported by the editor, so keys need not block on asking for it. */
    private int selection = SELECTION_UNKNOWN;
    // SharedPreferences holds listeners weakly: this field keeps it alive.
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener prefsListener = (data, key) -> {
        if (key == null || key.equals("models")) loadModels();
        if (key == null || key.equals("scale") || key.equals("gridLayout.v1") || key.startsWith("sharedCustom.")
                || key.equals("classicLayout") || key.equals("functionsOnRight") || key.equals("functionOrder")) keyboardDirty = true;
    };
    private boolean privateEditor;
    private boolean keyboardTouching;
    private final CandidateVisibility candidateVisibility = new CandidateVisibility();
    private boolean completingModel;
    private final android.os.Handler suggestionHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable suggestionRefresh = this::refreshModelsNow;
    private SuggestionQuery suggestionQuery;
    private List<String> displayedModels = Collections.emptyList();


    private List<String> layoutDraft;
    private boolean editingClassic, layoutRight;
    private String selectedLayoutKey;
    private int keyboardHeight;
    @Override public boolean onEvaluateFullscreenMode() { return false; }
    @Override public void onCreate() {
        super.onCreate();
        prefs = new Preferences(this);
        prefs.listen(prefsListener);
        loadModels();
    }
    /** Up to 20000 models: parse once off the input thread, again only when the catalog changes. */
    private void loadModels() {
        final int request = ++catalogRequest;
        new Thread(() -> {
            ModelMatcher.Index index = new ModelMatcher.Index(prefs.models());
            suggestionHandler.post(() -> {
                if (request != catalogRequest) return;
                modelCatalog = index;
                applyModelBar();
                refreshModels();
            });
        }, "keyboard-catalog").start();
    }
    @Override public View onCreateInputView() {
        host = new FrameLayout(this) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) keyboardTouching = true;
                try { return super.dispatchTouchEvent(event); }
                finally {
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) keyboardTouching = false;
                }
            }
        }; host.setBackgroundColor(Color.rgb(18,23,30));
        getWindow().getWindow().setNavigationBarColor(Color.rgb(18,23,30));
        getWindow().getWindow().getDecorView().setSystemUiVisibility(0);
        // Observe the system's outside-down notification without covering the host app.
        getWindow().getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH);
        getWindow().getWindow().getDecorView().setOnTouchListener((view,event) -> {
            if (event.getActionMasked() != MotionEvent.ACTION_OUTSIDE) return false;
            if (prefs.hideOnOutsideTouch() && isInputViewShown()) requestHideSelf(0);
            return true;
        });
        host.setPadding(0, 0, 0, dp(24));
        host.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(0, 0, 0, Math.max(dp(24), insets.getSystemWindowInsetBottom()));
            return insets;
        });
        showKeyboard(); return host;
    }
    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        // Trust the selection only after this editor has proved that it reports changes.
        selection = SELECTION_UNKNOWN;
    }
    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        int variation = info.inputType & android.text.InputType.TYPE_MASK_VARIATION;
        int type = info.inputType & android.text.InputType.TYPE_MASK_CLASS;
        privateEditor = (type == android.text.InputType.TYPE_CLASS_TEXT &&
                (variation == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                 variation == android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                 variation == android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
                (type == android.text.InputType.TYPE_CLASS_NUMBER && variation == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        inputActive = true;
        // The next background query records the new baseline; never wait for the editor here.
        candidateVisibility.beginEditor(null);
        if (host == null) return;
        if (keyboardReusable()) {
            applyModelBar();
            if (privateEditor) renderModels(Collections.emptyList());
            refreshModels();
        } else showKeyboard();
    }
    private boolean keyboardReusable() {
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        return !keyboardDirty && modelBar != null && builtWidth == m.widthPixels && builtHeight == m.heightPixels && builtDensity == m.densityDpi;
    }
    private String editorText() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || privateEditor) return null;
        ExtractedTextRequest request = new ExtractedTextRequest();
        request.hintMaxChars = 8192;
        request.hintMaxLines = 100;
        ExtractedText text = ic.getExtractedText(request, 0);
        // Only compare full snapshots, never cursor-relative or partial windows.
        if (text == null || text.text == null || text.startOffset != 0 || text.partialStartOffset >= 0) return null;
        return text.text.toString();
    }
    @Override public void onUpdateSelection(int oldStart, int oldEnd, int newStart, int newEnd, int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, candidatesStart, candidatesEnd);
        selection = newStart < 0 || newEnd < 0 ? SELECTION_UNKNOWN : newStart == newEnd ? SELECTION_NONE : SELECTION_RANGE;
        refreshModels();
    }
    @Override public void onFinishInputView(boolean finishingInput) {
        suggestionHandler.removeCallbacks(suggestionRefresh);
        if (suggestionQuery != null) suggestionQuery.invalidate();
        inputActive = false;
        if (modelBar != null) renderModels(Collections.emptyList());
        if (keyGrid != null) keyGrid.cancelTouches();
        keyboardTouching = false;
        super.onFinishInputView(finishingInput);
    }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private void panel(boolean keyboard) {
        suggestionHandler.removeCallbacks(suggestionRefresh);
        if (suggestionQuery != null) suggestionQuery.invalidate();
        displayedModels = Collections.emptyList();
        modelBar = null; modelItems = null; keyGrid = null; modelPool.clear();
        host.removeAllViews(); root = column();
        float screenWidth = getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density;
        float screenHeight = getResources().getDisplayMetrics().heightPixels / getResources().getDisplayMetrics().density;
        float base = Math.min(screenWidth, Math.min(480f, screenHeight * .72f));
        unit = base / 400f * prefs.scale();
        keyboardHeight = prefs.classicLayout() ? dp(288*unit) : dp(Math.min(Math.max(250,360*unit),screenHeight*.62f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(base * prefs.scale()), keyboard ? keyboardHeight + modelBarHeight() : dp(Math.min(330, screenHeight * .65f)), Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        root.setPadding(dp(4*unit), dp(4*unit), dp(4*unit), dp(4*unit));
        host.addView(root, lp);
    }
    private Button button(String label, Runnable action) {
        return button(label, action, false);
    }
    private Button inputButton(String label, Runnable action) {
        KeyboardButton b = (KeyboardButton) keyButton(label, action);
        b.setCommitOnDown(true);
        return b;
    }
    private Button keyButton(String label, Runnable action) {
        return button(label, action, true);
    }
    private Button button(String label, Runnable action, boolean keyboardKey) {
        Button b = keyboardKey ? new KeyboardButton(this) : new Button(this); b.setText(label); b.setAllCaps(false); b.setTextSize(Math.max(12, (label.contains("\n") ? 16 : 21)*unit));
        b.setIncludeFontPadding(false);
        b.setTextColor(Color.rgb(235,241,247)); b.setPadding(0,0,0,0); b.setMinHeight(0); b.setMinimumHeight(0); b.setMinWidth(0); b.setMinimumWidth(0);
        GradientDrawable bg = new GradientDrawable(); bg.setColor(Color.rgb(39,49,62)); bg.setCornerRadius(dp(8*unit));
        if (keyboardKey) {
            GradientDrawable pressed = new GradientDrawable(); pressed.setColor(Color.rgb(65,100,108)); pressed.setCornerRadius(dp(8*unit));
            android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
            states.addState(new int[]{android.R.attr.state_pressed}, pressed);
            states.addState(new int[]{}, bg);
            b.setBackground(states);
            b.setStateListAnimator(null);
        } else {
            b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x5578DDD0), bg, null));
        }
        b.setSoundEffectsEnabled(false);
        // Text first: haptics may block on a system call.
        if (keyboardKey) b.setOnClickListener(v -> { action.run(); feedback(v); });
        else b.setOnClickListener(v -> { feedback(v); action.run(); });
        return b;
    }
    private void feedback(View view) { if (prefs.vibration()) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING); }
    private void add(LinearLayout parent, View child, float weight) {
        boolean vertical = parent.getOrientation() == LinearLayout.VERTICAL;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(vertical ? -1 : 0, vertical ? 0 : -1, weight);
        lp.setMargins(dp(2*unit),dp(2*unit),dp(2*unit),dp(2*unit)); parent.addView(child, lp);
    }
    private void commit(String value) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null && ic.commitText(value,1)) edited();
        refreshModels();
    }
    /** Our own edits always leave a plain cursor behind. */
    private void edited() {
        candidateVisibility.edited();
        if (selection == SELECTION_RANGE) selection = SELECTION_NONE;
    }
    private void refreshModels() {
        suggestionHandler.removeCallbacks(suggestionRefresh);
        if (suggestionQuery != null) suggestionQuery.invalidate();
        if (modelBar != null && inputActive) suggestionHandler.postDelayed(suggestionRefresh, 120);
    }
    @Override public void onDestroy() {
        catalogRequest++;
        if (prefs != null) prefs.unlisten(prefsListener);
        suggestionHandler.removeCallbacks(suggestionRefresh);
        if (suggestionQuery != null) suggestionQuery.invalidate();
        if (suggestionQuery != null) suggestionQuery.close();
        super.onDestroy();
    }
    private void refreshModelsNow() {
        if (modelBar == null || completingModel) return;
        if (keyboardTouching) { refreshModels(); return; }
        InputConnection ic = getCurrentInputConnection();
        if (!prefs.modelSuggestions() || modelCatalog.isEmpty() || privateEditor || ic == null || selection == SELECTION_RANGE) {
            renderModels(Collections.emptyList());
            return;
        }
        if (suggestionQuery == null) suggestionQuery = new SuggestionQuery();
        suggestionQuery.request(ic, modelCatalog, candidateVisibility.dismissed(), selection != SELECTION_NONE, (matches, snapshot) -> {
            if (modelBar == null) return;
            if (keyboardTouching) { refreshModels(); return; }
            if (candidateVisibility.dismissed()) candidateVisibility.observe(snapshot);
            renderModels(candidateVisibility.dismissed() ? Collections.emptyList() : matches);
        });
    }
    private void renderModels(List<String> matches) {
        if (displayedModels.equals(matches)) return;
        displayedModels = new ArrayList<>(matches);
        for (int i = 0; i < matches.size(); i++) {
            if (i == modelPool.size()) modelPool.add(modelChoice());
            Button choice = modelPool.get(i);
            String model = matches.get(i);
            if (!model.equals(choice.getTag())) {
                choice.setTag(model); choice.setText(model); choice.setContentDescription("输入型号 " + model);
            }
            choice.setVisibility(View.VISIBLE);
            if (choice.getParent() == null) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2,-1);
                lp.setMargins(dp(2),dp(2),dp(2),dp(2)); modelItems.addView(choice,lp);
            }
        }
        for (int i = matches.size(); i < modelItems.getChildCount(); i++) modelItems.getChildAt(i).setVisibility(View.GONE);
        // INVISIBLE keeps the reserved strip: the keyboard and the app behind it must not resize while typing.
        modelBar.setVisibility(matches.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        modelBar.scrollTo(0,0);
    }
    private Button modelChoice() {
        Button choice = button("", () -> { });
        choice.setOnClickListener(v -> { feedback(v); completeModel((String)v.getTag()); });
        choice.setTextSize(18); choice.setPadding(dp(12),0,dp(12),0);
        return choice;
    }
    /** Build reusable candidate buttons while nothing else is happening, a few at a time. */
    private void prepareModelPool() {
        final LinearLayout items = modelItems;
        android.os.Looper.myQueue().addIdleHandler(() -> {
            if (items != modelItems || modelBarHeight() == 0) return false;
            for (int i = 0; i < 3 && modelPool.size() < ModelMatcher.Index.LIMIT; i++) modelPool.add(modelChoice());
            return modelPool.size() < ModelMatcher.Index.LIMIT;
        });
    }
    private int modelBarHeight() {
        return prefs.modelSuggestions() && prefs.hasModels() && !privateEditor ? dp(48) : 0;
    }
    /** Height depends on settings and editor type only, never on whether candidates match. */
    private void applyModelBar() {
        if (modelBar == null) return;
        android.view.ViewGroup.LayoutParams lp = root.getLayoutParams();
        int height = keyboardHeight + modelBarHeight();
        if (lp.height != height) { lp.height = height; root.setLayoutParams(lp); }
    }
    private void completeModel(String model) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence selected = ic.getSelectedText(0);
        if (selected != null && selected.length() != 0) { refreshModels(); return; }
        String prefix = ModelMatcher.prefix(ic.getTextBeforeCursor(ModelMatcher.CONTEXT_LIMIT,0));
        int suffix = ModelMatcher.suffixLength(ic.getTextAfterCursor(ModelMatcher.CONTEXT_LIMIT,0));
        if (suffix < 0 || !modelCatalog.match(prefix).contains(model)) { refreshModels(); return; }
        completingModel = true;
        ic.beginBatchEdit();
        try {
            ic.finishComposingText();
            if (ic.deleteSurroundingText(prefix.length(),suffix) && ic.commitText(model,1)) {
                candidateVisibility.dismiss(editorText());
            }
        } finally { ic.endBatchEdit(); completingModel = false; }
        suggestionHandler.removeCallbacks(suggestionRefresh);
        if (suggestionQuery != null) suggestionQuery.invalidate();
        if (candidateVisibility.dismissed()) renderModels(Collections.emptyList());
        else refreshModels();
    }
    static boolean search(InputConnection ic) {
        if (ic == null) return false;
        ic.finishComposingText();
        // Ask the focused editor to search; never insert text or submit a different action.
        return ic.performEditorAction(EditorInfo.IME_ACTION_SEARCH);
    }
    private void search() {
        if (!search(getCurrentInputConnection())) Toast.makeText(this,"搜索未发送，请重新点击应用的搜索框",Toast.LENGTH_SHORT).show();
    }
    void clear(InputConnection ic) {
        if (ic == null) return;
        ic.beginBatchEdit();
        try {
            ic.finishComposingText();
            // Never use cut: it would write the user's text to the clipboard.
            if (ic.performContextMenuAction(android.R.id.selectAll)) {
                if (ic.commitText("", 1)) edited();
            }
            else Toast.makeText(this,"此输入框不支持全清，请在应用内选择全部后删除",Toast.LENGTH_SHORT).show();
        } finally { ic.endBatchEdit(); }
        refreshModels();
    }
    private void backspace() {
        InputConnection ic = getCurrentInputConnection(); if (ic == null) return;
        boolean range = selection == SELECTION_RANGE;
        if (selection == SELECTION_UNKNOWN) {
            CharSequence selected = ic.getSelectedText(0);
            range = selected != null && selected.length() > 0;
        }
        boolean changed = range ? ic.commitText("",1) : ic.deleteSurroundingTextInCodePoints(1,0);
        if (changed) edited();
        refreshModels();
    }
    private void longPress(Button button, Runnable action) { button.setOnLongClickListener(v -> { feedback(v); action.run(); return true; }); }
    private void showKeyboard() {
        panel(true);
        modelBar = new HorizontalScrollView(this); modelBar.setHorizontalScrollBarEnabled(false); modelBar.setVisibility(View.INVISIBLE);
        modelItems = new LinearLayout(this); modelBar.addView(modelItems,new HorizontalScrollView.LayoutParams(-2,-1));
        FrameLayout keyboardFrame = new FrameLayout(this);
        root.addView(keyboardFrame,new LinearLayout.LayoutParams(-1,-1));
        keyboardFrame.addView(modelBar,new FrameLayout.LayoutParams(-1,dp(48),Gravity.TOP));
        KeyboardGrid grid = keyGrid = new KeyboardGrid(this);
        keyboardFrame.addView(grid,new FrameLayout.LayoutParams(-1,keyboardHeight-root.getPaddingTop()-root.getPaddingBottom(),Gravity.BOTTOM));
        if (prefs.classicLayout()) populateClassic(grid,prefs.functionOrder(),prefs.functionsOnRight(),false);
        else populateGrid(grid,prefs.gridLayout(),false);
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        builtWidth = m.widthPixels; builtHeight = m.heightPixels; builtDensity = m.densityDpi;
        keyboardDirty = false;
        prepareModelPool();
        refreshModels();
    }
    private void populateGrid(KeyboardGrid grid, List<String> keys, boolean preview) {
        for (int i=0;i<keys.size();i++) {
            String key=keys.get(i);
            if (!key.equals("tail")) grid.put(preview?layoutButton(key,key,i):functionButton(key),i,key.equals("0")?2:1);
        }
    }
    private void populateClassic(KeyboardGrid grid, List<String> order, boolean right, boolean preview) {
        for (int i=0;i<order.size();i++) {
            // Preserve 0.1.x IDs on disk. Both layouts use the same first two public-library bindings.
            String id=order.get(i);
            String key=id.equals("combo")?"custom0":id.equals("letter")?"custom1":id;
            grid.putClassicFunction(preview?layoutButton(id,key,i):functionButton(key),i,right);
        }
        for (int i=0;i<12;i++) {
            if (i==10) continue; // Second half of the wide zero.
            String key=i==11?"search":i==9?"0":Integer.toString(i+1);
            Button item;
            if (preview) {
                item=button(keyLabel(key),()->{});
                item.setEnabled(false); item.setClickable(false); item.setAlpha(.5f); fitContent(item);
            } else item=functionButton(key);
            grid.putClassicNumber(item,i,i==9?2:1,right);
        }
    }
    private String functionName(String key) {
        if(key.startsWith("custom")) return "自定义 " + (Integer.parseInt(key.substring(6))+1);
        switch(key) {
            case "clear": return "全清";
            case "minus": return "减号";
            case "delete": return "退格";
            case "search": return "搜索";
            default: return key;
        }
    }
    private String keyLabel(String key) {
        if(key.startsWith("custom")) return prefs.customs().current(Integer.parseInt(key.substring(6)));
        return key.equals("minus")?"−":functionName(key);
    }
    private Button functionButton(String key) {
        Button b;
        if(key.startsWith("custom")) {
            int slot=Integer.parseInt(key.substring(6)); String value=prefs.customs().current(slot);
            b=keyButton(value,()->commit(value));
            b.setContentDescription(value+"，"+functionName(key)+"，长按选择公共库");
            longPress(b,()->candidates(slot,false));
        } else switch(key) {
            case "clear": b=keyButton("全清",()->clear(getCurrentInputConnection())); longPress(b,this::settings); break;
            case "minus": b=inputButton("−",()->commit("-")); break;
            case "delete": b=inputButton("退格",this::backspace); break;
            case "search": b=keyButton("搜索",this::search); b.setTextColor(Color.rgb(120,221,208)); break;
            default: b=inputButton(key,()->commit(key));
        }
        fitContent(b); return b;
    }
    private void fitContent(Button b) {
        b.setMaxLines(2);
        b.setPadding(dp(3),0,dp(3),0);
        b.setAutoSizeTextTypeUniformWithConfiguration(8, Math.max(12,Math.round(21*unit)), 1, android.util.TypedValue.COMPLEX_UNIT_SP);
    }
    private void editCandidate(String original) {
        android.content.Intent intent = new android.content.Intent(this, CandidateEditorActivity.class);
        if (original != null) intent.putExtra("original",original);
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
    }
    private void openLayoutEditor() {
        editingClassic=prefs.classicLayout();
        layoutRight=prefs.functionsOnRight();
        layoutDraft=editingClassic?prefs.functionOrder():prefs.gridLayout();
        selectedLayoutKey=null; layoutEditor();
    }
    private void moveLayout(String source,int target) {
        if (editingClassic) Collections.swap(layoutDraft,layoutDraft.indexOf(source),target);
        else {
            List<String> moved=KeyLayout.move(layoutDraft,source,target);
            if(moved==null) { Toast.makeText(this,"0 需要同行连续两格，请选择其他位置",Toast.LENGTH_SHORT).show(); return; }
            layoutDraft=moved;
        }
        selectedLayoutKey=null; layoutEditor();
    }
    private Button layoutButton(String id,String key,int position) {
        Button item=button(keyLabel(key),()->{
            if(selectedLayoutKey==null) {selectedLayoutKey=id;layoutEditor();}
            else moveLayout(selectedLayoutKey,position);
        });
        fitContent(item); item.setContentDescription("调整位置："+functionName(key));
        if(id.equals(selectedLayoutKey)) item.setTextColor(Color.rgb(120,221,208));
        item.setOnLongClickListener(v->{selectedLayoutKey=null;return v.startDragAndDrop(ClipData.newPlainText("layout",id),new View.DragShadowBuilder(v),id,0);});
        item.setOnDragListener((v,event)->{
            switch(event.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED: return event.getLocalState() instanceof String && layoutDraft.contains((String)event.getLocalState());
                case DragEvent.ACTION_DRAG_ENTERED: v.setAlpha(.45f); return true;
                case DragEvent.ACTION_DRAG_EXITED:
                case DragEvent.ACTION_DRAG_ENDED: v.setAlpha(1f); return true;
                case DragEvent.ACTION_DROP:
                    String source=(String)event.getLocalState(); host.post(()->moveLayout(source,position)); return true;
                default: return true;
            }
        });
        return item;
    }
    private void layoutEditor() {
        panel(false);
        LinearLayout header=new LinearLayout(this); root.addView(header,new LinearLayout.LayoutParams(-1,dp(44)));
        add(header,button("取消",this::settings),1);
        String mirrorLabel=editingClassic?(layoutRight?"功能列移到左侧":"功能列移到右侧"):"左右镜像";
        Button mirror=button(mirrorLabel,()->{
            if (editingClassic) layoutRight=!layoutRight;
            else layoutDraft=KeyLayout.mirror(layoutDraft);
            selectedLayoutKey=null;layoutEditor();
        }); mirror.setTextSize(16); add(header,mirror,2);
        TextView hint=new TextView(this);
        hint.setText(editingClassic?"长按拖动或依次点选两个功能键换位。数字区固定。":"长按拖动换位，落点高亮；也可依次点选两个键。0 始终占两格。");
        hint.setTextSize(12); hint.setTextColor(Color.rgb(179,192,205)); root.addView(hint);
        ScrollView scroll=new ScrollView(this); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        KeyboardGrid grid=new KeyboardGrid(this); scroll.addView(grid,new ScrollView.LayoutParams(-1,dp(editingClassic?212:300)));
        if (editingClassic) populateClassic(grid,layoutDraft,layoutRight,true);
        else populateGrid(grid,layoutDraft,true);
        LinearLayout actions=new LinearLayout(this); root.addView(actions,new LinearLayout.LayoutParams(-1,dp(44)));
        Button reset=button("恢复默认",()->{
            layoutDraft=editingClassic?Preferences.defaultOrder():KeyLayout.defaults();
            layoutRight=false; selectedLayoutKey=null; layoutEditor();
        }); reset.setTextSize(16); add(actions,reset,1);
        add(actions,button("保存",()->{
            if (editingClassic) prefs.saveLayout(layoutRight,layoutDraft);
            else prefs.saveGridLayout(layoutDraft);
            showKeyboard();
        }),1);
    }
    private void toolbar(String title, String action, Runnable run) {
        LinearLayout bar = new LinearLayout(this); root.addView(bar,new LinearLayout.LayoutParams(-1,dp(44)));
        add(bar,button("返回",this::showKeyboard),1); add(bar,button(title,()->{}),2); if(action != null) add(bar,button(action,run),1);
    }
    private void candidates(int slot, boolean editing) {
        panel(false); toolbar("公共库 · "+(slot+1),editing?"完成":"编辑",()->candidates(slot,!editing));
        ScrollView scroll=new ScrollView(this); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout list=column(); scroll.addView(list);
        for(String value:prefs.customs().items()) {
            LinearLayout item=column(); list.addView(item);
            Button select=button((value.equals(prefs.customs().current(slot))?"✓ ":"")+value,()->{prefs.customs().select(slot,value);if(editing)candidates(slot,true);else showKeyboard();});
            fitContent(select); item.addView(select,new LinearLayout.LayoutParams(-1,dp(48)));
            if(editing) {
                LinearLayout actions=new LinearLayout(this); item.addView(actions,new LinearLayout.LayoutParams(-1,dp(44)));
                Button modify=button("修改",()->editCandidate(value)); modify.setTextSize(14); add(actions,modify,1);
                Button handle=button("↕",()->Toast.makeText(this,"长按拖动排序，所有自定义键共用此顺序",Toast.LENGTH_SHORT).show());
                handle.setContentDescription("长按拖动排序 "+value);
                longPress(handle,()->handle.startDragAndDrop(ClipData.newPlainText("candidate",value),new View.DragShadowBuilder(handle),value,0)); add(actions,handle,1);
                Button remove=button("删除",()->deleteCandidate(slot,value)); remove.setTextSize(14); add(actions,remove,1);
                item.setOnDragListener((v,event)->{
                    if(event.getAction()==DragEvent.ACTION_DRAG_STARTED) return event.getLocalState() instanceof String && prefs.customs().items().contains(event.getLocalState());
                    if(event.getAction()==DragEvent.ACTION_DRAG_ENTERED) v.setAlpha(.5f);
                    if(event.getAction()==DragEvent.ACTION_DRAG_EXITED || event.getAction()==DragEvent.ACTION_DRAG_ENDED) v.setAlpha(1f);
                    if(event.getAction()==DragEvent.ACTION_DROP) {
                        List<String> values=prefs.customs().items(); String source=(String)event.getLocalState(); int target=values.indexOf(value);
                        if(target>=0 && values.remove(source)) {values.add(target,source);prefs.customs().reorder(values);host.post(()->candidates(slot,true));}
                    }
                    return true;
                });
            }
        }
        if(editing) root.addView(button("＋ 添加到公共库",()->editCandidate(null)),new LinearLayout.LayoutParams(-1,dp(46)));
    }
    private void deleteCandidate(int slot,String value) {
        CustomLibrary library=prefs.customs(); List<String> values=library.items();
        if(values.size()==1) {Toast.makeText(this,"至少保留一个候选",Toast.LENGTH_SHORT).show();return;}
        List<Integer> users=library.users(value);
        if(users.isEmpty()) {library.delete(value,null);candidates(slot,true);return;}
        panel(false);
        Button cancel=button("取消删除",()->candidates(slot,true)); root.addView(cancel,new LinearLayout.LayoutParams(-1,dp(44)));
        List<String> names=new ArrayList<>(); for(int user:users) names.add(Integer.toString(user+1));
        TextView hint=new TextView(this); hint.setText("删除「"+value+"」将影响自定义键 "+String.join("、",names)+"。请选择替代内容，选定后才会删除：");
        hint.setTextColor(Color.rgb(235,241,247)); hint.setTextSize(14); root.addView(hint);
        ScrollView scroll=new ScrollView(this); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1)); LinearLayout list=column();scroll.addView(list);
        for(String replacement:values) if(!replacement.equals(value)) {
            Button choose=button(replacement,()->{prefs.customs().delete(value,replacement);candidates(slot,true);}); fitContent(choose); list.addView(choose,new LinearLayout.LayoutParams(-1,dp(48)));
        }
    }
    private void resetCustomLibrary() {
        panel(false); toolbar("恢复公共库",null,null);
        TextView hint=new TextView(this); hint.setText("这会删除公共库自定义内容并重置全部 10 个自定义键。按键布局、型号库和其他设置不变。");
        hint.setTextColor(Color.rgb(235,241,247)); hint.setTextSize(16); root.addView(hint);
        root.addView(button("取消",this::settings),new LinearLayout.LayoutParams(-1,dp(48)));
        root.addView(button("确认恢复",()->{prefs.resetCandidates();settings();}),new LinearLayout.LayoutParams(-1,dp(48)));
    }
    private void settings() {
        panel(false); toolbar("设置",null,null);
        ScrollView scroll = new ScrollView(this); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout options = column(); scroll.addView(options);
        Switch classic = new Switch(this); classic.setText("使用老版布局");
        classic.setTextSize(16); classic.setTextColor(Color.rgb(235,241,247));
        classic.setChecked(prefs.classicLayout());
        classic.setOnCheckedChangeListener((button,checked) -> prefs.classicLayout(checked));
        options.addView(classic,new LinearLayout.LayoutParams(-1,dp(48)));
        TextView layoutHint = new TextView(this);
        layoutHint.setText("3×4 数字区加一列功能键，关闭后恢复 5×5。");
        layoutHint.setPadding(0,0,0,dp(6));
        layoutHint.setTextColor(Color.rgb(179,192,205)); layoutHint.setTextSize(12);
        options.addView(layoutHint);
        Button layout = button("按键布局",this::openLayoutEditor); options.addView(layout,new LinearLayout.LayoutParams(-1,dp(48)));
        Switch outside = new Switch(this); outside.setText("触碰键盘外区域时收起");
        outside.setTextSize(16); outside.setTextColor(Color.rgb(235,241,247));
        outside.setChecked(prefs.hideOnOutsideTouch());
        outside.setOnCheckedChangeListener((button,checked) -> prefs.hideOnOutsideTouch(checked));
        options.addView(outside,new LinearLayout.LayoutParams(-1,dp(56)));
        TextView outsideHint = new TextView(this);
        outsideHint.setText("默认开启。触碰上方表格或其他键盘外位置即收起，不必等拖动。");
        outsideHint.setTextColor(Color.rgb(179,192,205)); outsideHint.setTextSize(12);
        options.addView(outsideHint);
        Switch suggestions = new Switch(this); suggestions.setText("输入后显示型号候选");
        suggestions.setTextColor(Color.rgb(235,241,247)); suggestions.setChecked(prefs.modelSuggestions());
        suggestions.setOnCheckedChangeListener((b,checked) -> prefs.modelSuggestions(checked));
        options.addView(suggestions,new LinearLayout.LayoutParams(-1,dp(48)));
        Button models = button("导入型号（已保存 " + prefs.models().size() + " 个）", () -> {
            android.content.Intent intent = new android.content.Intent(this, ModelImportActivity.class);
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(intent);
        }); models.setTextSize(17); options.addView(models,new LinearLayout.LayoutParams(-1,dp(48)));
        Button resize=button("上下拖动此处调整大小 · "+Math.round(prefs.scale()*100)+"%",()->{});
        final float[] initial=new float[2];
        resize.setOnTouchListener((v,event)->{ if(event.getAction()==MotionEvent.ACTION_DOWN){initial[0]=event.getRawY();initial[1]=prefs.scale();return true;} if(event.getAction()==MotionEvent.ACTION_MOVE){prefs.scale(initial[1]+(initial[0]-event.getRawY())/dp(400)); resize.setText("大小 · "+Math.round(prefs.scale()*100)+"%");return true;} if(event.getAction()==MotionEvent.ACTION_UP){v.performClick();settings();return true;} return true; });
        options.addView(resize,new LinearLayout.LayoutParams(-1,dp(48)));
        Switch vibration=new Switch(this); vibration.setText("按键震动"); vibration.setTextColor(Color.rgb(235,241,247)); vibration.setChecked(prefs.vibration()); vibration.setOnCheckedChangeListener((b,checked)->prefs.vibration(checked)); options.addView(vibration,new LinearLayout.LayoutParams(-1,dp(48)));
        options.addView(button("恢复默认大小",()->{prefs.scale(1);settings();}),new LinearLayout.LayoutParams(-1,dp(48)));

        options.addView(button("恢复默认候选（公共库）",this::resetCustomLibrary),new LinearLayout.LayoutParams(-1,dp(48)));
        options.addView(button("切换其他输入法",()->((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker()),new LinearLayout.LayoutParams(-1,dp(48)));
    }
}

