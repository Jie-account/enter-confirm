package local.enterconfirm;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.AbsListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class MainActivity extends Activity {
    private static final String STATE_ONLY_ENABLED = "only_enabled";

    private final ExecutorService catalogExecutor = new ThreadPoolExecutor(0, 1,
            10, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private final LruCache<String, Drawable.ConstantState> icons = new LruCache<>(24);
    private final BroadcastReceiver appsChanged = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction())
                    && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
                return;
            }
            catalogDirty = true;
            loadCatalogIfNeeded();
        }
    };
    private Rules rules;
    private TextView serviceStatus;
    private TextView appCount;
    private TextView empty;
    private CheckBox onlyEnabled;
    private EditText search;
    private AppAdapter adapter;
    private ListView list;
    private LinearLayout sectionBar;
    private final Map<Character, Integer> sections = new LinkedHashMap<>();
    private final Map<Character, TextView> sectionButtons = new LinkedHashMap<>();
    private Character highlightedSection;
    private Character jumpedSection;
    private List<AppCatalog.App> allApps = Collections.emptyList();
    private boolean resumed;
    private boolean catalogDirty = true;
    private boolean catalogLoading;
    private final Runnable connectionChanged = this::showConnectionStatus;
    private final ContentObserver authorizationChanged = new ContentObserver(
            new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) { showConnectionStatus(); }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        rules = new Rules(this);

        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(getColor(R.color.background));
        root.setFocusableInTouchMode(true);
        int side = dp(20);
        root.setPadding(side, dp(14), side, dp(5));
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(side + bars.left, dp(14) + bars.top, side + bars.right,
                        dp(5) + bars.bottom);
                return insets;
            });
        }
        setContentView(root);
        root.addView(Ui.text(this, getString(R.string.app_name), 28, R.color.text_main, true));

        LinearLayout statusCard = Ui.column(this);
        statusCard.setBackground(Ui.rounded(this, R.color.surface, 16));
        statusCard.setPadding(dp(14), dp(12), dp(14), dp(8));
        root.addView(statusCard, spaced(14));
        serviceStatus = Ui.text(this, "", 15, R.color.text_secondary, false);
        statusCard.addView(serviceStatus);
        LinearLayout serviceActions = new LinearLayout(this);
        statusCard.addView(serviceActions);
        View settings = Ui.button(this, R.string.open_accessibility_settings, false);
        settings.setOnClickListener(view -> openServiceSettings());
        serviceActions.addView(settings, new LinearLayout.LayoutParams(0, -2, 1));
        if ("HUAWEI".equalsIgnoreCase(Build.MANUFACTURER)) {
            View background = Ui.button(this, R.string.background_help, false);
            background.setOnClickListener(view -> showBackgroundHelp());
            serviceActions.addView(background, new LinearLayout.LayoutParams(0, -2, 1));
        }

        Switch master = new Switch(this);
        master.setText(R.string.master_switch);
        master.setTextColor(getColor(R.color.text_main));
        master.setTextSize(17);
        master.setMinHeight(dp(48));
        master.setChecked(rules.active());
        master.setOnCheckedChangeListener((button, value) -> rules.setActive(value));
        statusCard.addView(master);

        root.addView(Ui.text(this, getString(R.string.apps_heading), 21, R.color.text_main, true),
                spaced(16));
        LinearLayout appControls = new LinearLayout(this);
        appControls.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(appControls);
        appCount = Ui.text(this, "", 14, R.color.text_secondary, false);
        appControls.addView(appCount, new LinearLayout.LayoutParams(0, -2, 1));
        onlyEnabled = new CheckBox(this);
        onlyEnabled.setText(R.string.only_enabled_apps);
        onlyEnabled.setTextSize(14);
        onlyEnabled.setTextColor(getColor(R.color.text_main));
        onlyEnabled.setMinHeight(dp(48));
        onlyEnabled.setChecked(state != null && state.getBoolean(STATE_ONLY_ENABLED));
        appControls.addView(onlyEnabled, new LinearLayout.LayoutParams(0, -2, 1));
        search = new EditText(this);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setHint(R.string.search_apps);
        search.setTextSize(16);
        search.setTextColor(getColor(R.color.text_main));
        search.setHintTextColor(getColor(R.color.text_secondary));
        search.setMinHeight(dp(48));
        search.setPadding(dp(12), 0, dp(12), 0);
        search.setBackground(Ui.rounded(this, R.color.surface, 12));
        root.addView(search, spaced(8));

        LinearLayout results = new LinearLayout(this);
        list = new ListView(this);
        list.setDividerHeight(0);
        list.setClipToPadding(false);
        list.setPadding(0, dp(4), 0, dp(6));
        empty = Ui.text(this, getString(R.string.loading_apps), 16, R.color.text_secondary,
                false);
        empty.setGravity(Gravity.CENTER);
        root.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(results, new LinearLayout.LayoutParams(-1, 0, 1));
        results.addView(list, new LinearLayout.LayoutParams(0, -1, 1));
        sectionBar = Ui.column(this);
        sectionBar.setPadding(0, dp(4), 0, dp(4));
        LinearLayout.LayoutParams sectionSize = new LinearLayout.LayoutParams(dp(38), -1);
        sectionSize.setMarginStart(dp(4));
        results.addView(sectionBar, sectionSize);
        list.setEmptyView(empty);
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int state) {
                if (state == SCROLL_STATE_TOUCH_SCROLL) {
                    jumpedSection = null;
                }
            }

            @Override
            public void onScroll(AbsListView view, int first, int visible, int total) {
                syncSection(first, visible);
            }
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable value) {
                updateListFromStart();
            }
        });
        onlyEnabled.setOnCheckedChangeListener((button, checked) -> updateListFromStart());
        observeAppChanges();
        root.requestFocus();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(STATE_ONLY_ENABLED, onlyEnabled.isChecked());
    }

    private void observeAppChanges() {
        IntentFilter packages = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addAction(Intent.ACTION_PACKAGE_REPLACED);
        packages.addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED);
        packages.addDataScheme("package");
        registerReceiver(appsChanged, packages);
        IntentFilter storage = new IntentFilter(Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE);
        storage.addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_UNAVAILABLE);
        registerReceiver(appsChanged, storage);
    }

    @Override
    protected void onStart() {
        super.onStart();
        ConfirmService.addConnectionListener(connectionChanged);
        getContentResolver().registerContentObserver(Settings.Secure.getUriFor(
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, authorizationChanged);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        loadCatalogIfNeeded();
        showConnectionStatus();
    }

    @Override
    protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override
    protected void onStop() {
        ConfirmService.removeConnectionListener(connectionChanged);
        getContentResolver().unregisterContentObserver(authorizationChanged);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(appsChanged);
        catalogExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            icons.evictAll();
        }
    }

    private void loadCatalogIfNeeded() {
        if (!resumed || !catalogDirty || catalogLoading) {
            return;
        }
        catalogDirty = false;
        catalogLoading = true;
        catalogExecutor.execute(() -> {
            // 桌面入口、名称和拼音排序放在后台线程，图标只在列表绑定时加载。
            List<AppCatalog.App> apps = new AppCatalog(this).launchableApps();
            runOnUiThread(() -> {
                if (isDestroyed()) {
                    return;
                }
                catalogLoading = false;
                if (resumed && catalogDirty) {
                    loadCatalogIfNeeded();
                    return;
                }
                icons.evictAll();
                allApps = apps;
                updateSelectedCount();
                updateList();
            });
        });
    }

    private void openServiceSettings() {
        if (serviceEnabled()) {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.consent_title)
                .setMessage(R.string.consent_body)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.go_to_settings, (dialog, which) ->
                        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                .show();
    }

    private boolean serviceEnabled() {
        ComponentName component = new ComponentName(this, ConfirmService.class);
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        TextUtils.SimpleStringSplitter entries = new TextUtils.SimpleStringSplitter(':');
        entries.setString(enabled == null ? "" : enabled);
        for (String entry : entries) {
            if (component.equals(ComponentName.unflattenFromString(entry))) {
                return true;
            }
        }
        return false;
    }

    private void showConnectionStatus() {
        int status = R.string.service_disconnected;
        if (serviceEnabled()) {
            status = ConfirmService.isConnected() ? R.string.service_connected
                    : R.string.service_pending;
        }
        serviceStatus.setText(status);
    }

    private void showBackgroundHelp() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.background_help)
                .setMessage(R.string.huawei_background_help)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.open_app_details, (dialog, which) ->
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", getPackageName(), null))))
                .show();
    }

    private void updateListFromStart() {
        updateList();
        list.setSelection(0);
        highlightSection(adapter.apps.isEmpty() ? null : adapter.getItem(0).section());
    }

    private void updateList() {
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        boolean enabledOnly = onlyEnabled.isChecked();
        List<AppCatalog.App> filtered = allApps;
        if (enabledOnly || !query.isEmpty()) {
            filtered = new ArrayList<>();
            for (AppCatalog.App app : allApps) {
                if (app.matches(query) && (!enabledOnly || rules.isEnabled(app.packageName()))) {
                    filtered.add(app);
                }
            }
        }
        if (filtered.isEmpty() && (!catalogLoading || !allApps.isEmpty())) {
            empty.setText(enabledOnly && query.isEmpty() ? R.string.no_enabled_apps : R.string.no_apps);
        }
        sections.clear();
        for (int i = 0; i < filtered.size(); i++) {
            sections.putIfAbsent(filtered.get(i).section(), i);
        }
        jumpedSection = null;
        adapter.apps = filtered;
        ((View) list.getParent()).setVisibility(filtered.isEmpty() ? View.GONE : View.VISIBLE);
        rebuildSectionBar();
        adapter.notifyDataSetChanged();
        syncSection(list.getFirstVisiblePosition(), list.getChildCount());
    }

    private void updateSelectedCount() {
        int selected = 0;
        for (AppCatalog.App app : allApps) {
            if (rules.isEnabled(app.packageName())) {
                selected++;
            }
        }
        appCount.setText(getString(R.string.app_count, selected));
    }

    private void refreshVisibleRule(String packageName) {
        for (int i = 0; i < list.getChildCount(); i++) {
            AppRow row = (AppRow) list.getChildAt(i);
            if (row.app.packageName().equals(packageName)) {
                row.refreshRule();
                return;
            }
        }
    }

    private Drawable loadIcon(AppCatalog.App app) {
        Drawable.ConstantState cached = icons.get(app.packageName());
        if (cached != null) {
            return cached.newDrawable();
        }
        Drawable icon = app.info().loadIcon(getPackageManager());
        Drawable.ConstantState state = icon.getConstantState();
        if (state != null) {
            icons.put(app.packageName(), state);
        }
        return icon;
    }

    private void rebuildSectionBar() {
        if (sectionButtons.keySet().equals(sections.keySet())) {
            return;
        }
        sectionBar.removeAllViews();
        sectionButtons.clear();
        highlightedSection = null;
        sectionBar.setVisibility(sections.isEmpty() ? View.GONE : View.VISIBLE);
        for (char section : sections.keySet()) {
            String label = String.valueOf(section);
            TextView button = Ui.text(this, label, 12, R.color.text_secondary, true);
            button.setGravity(Gravity.CENTER);
            button.setIncludeFontPadding(false);
            button.setAutoSizeTextTypeUniformWithConfiguration(8, 12, 1,
                    TypedValue.COMPLEX_UNIT_SP);
            button.setContentDescription(getString(R.string.jump_section, label));
            button.setFocusable(true);
            button.setOnClickListener(view -> {
                jumpedSection = section;
                highlightSection(section);
                list.setSelectionFromTop(sections.get(section), 0);
            });
            sectionBar.addView(button, new LinearLayout.LayoutParams(-1, 0, 1));
            sectionButtons.put(section, button);
            styleSection(button);
        }
    }

    private void syncSection(int first, int visible) {
        if (jumpedSection != null) {
            return;
        }
        if (adapter.apps.isEmpty()) {
            highlightSection(null);
            return;
        }
        int position = Math.min(first, adapter.getCount() - 1);
        if (visible > 0 && first > 0 && first + visible >= adapter.getCount()
                && !list.canScrollVertically(1)) {
            position = adapter.getCount() - 1;
        }
        highlightSection(adapter.getItem(position).section());
    }

    private void highlightSection(Character section) {
        if (Objects.equals(highlightedSection, section)) {
            return;
        }
        if (highlightedSection != null) {
            sectionButtons.get(highlightedSection).setSelected(false);
        }
        highlightedSection = section;
        if (section != null) {
            sectionButtons.get(section).setSelected(true);
        }
    }

    private void styleSection(TextView button) {
        int[][] states = {{android.R.attr.state_selected}, {}};
        button.setTextColor(new ColorStateList(states, new int[] {
                getColor(R.color.accent_text), getColor(R.color.text_secondary)
        }));
        GradientDrawable background = Ui.rounded(this, R.color.accent, 9);
        background.setColor(new ColorStateList(states, new int[] {
                getColor(R.color.accent), Color.TRANSPARENT
        }));
        int ink = (getColor(R.color.accent) & 0x00FFFFFF) | 0x33000000;
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(ink), background,
                Ui.rounded(this, R.color.surface, 9)));
    }

    private void editRule(AppCatalog.App app) {
        String packageName = app.packageName();
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = Ui.column(this);
        content.setPadding(dp(24), dp(12), dp(24), dp(12));
        scroll.addView(content);
        TextView initialLabel = Ui.text(this, getString(R.string.initial_confirmation),
                14, R.color.text_main, true);
        content.addView(initialLabel);
        ConfirmationEditor initial = new ConfirmationEditor(false, rules.confirmation(packageName, false));
        initialLabel.setLabelFor(initial.selection.getId());
        content.addView(initial);

        Switch separateReturn = new Switch(this);
        separateReturn.setText(R.string.short_return_switch);
        separateReturn.setMinHeight(dp(48));
        separateReturn.setChecked(rules.shortReturnEnabled(packageName));
        content.addView(separateReturn, spaced(8));
        LinearLayout returnSettings = Ui.column(this);
        content.addView(returnSettings);
        returnSettings.addView(Ui.text(this, getString(R.string.short_return_help),
                14, R.color.text_secondary, false));
        EditText minutes = numberField(R.string.short_return_minutes,
                rules.configuredReturnMinutes(packageName), 2);
        returnSettings.addView(minutes, spaced(4));
        TextView returnLabel = Ui.text(this, getString(R.string.short_return_confirmation),
                14, R.color.text_main, true);
        returnSettings.addView(returnLabel, spaced(12));
        ConfirmationEditor shortReturn = new ConfirmationEditor(true, rules.confirmation(packageName, true));
        returnLabel.setLabelFor(shortReturn.selection.getId());
        returnSettings.addView(shortReturn);

        int visibility = separateReturn.isChecked() ? View.VISIBLE : View.GONE;
        initialLabel.setVisibility(visibility);
        returnSettings.setVisibility(visibility);
        separateReturn.setOnCheckedChangeListener((button, checked) -> {
            initialLabel.setVisibility(checked ? View.VISIBLE : View.GONE);
            returnSettings.setVisibility(checked ? View.VISIBLE : View.GONE);
        });

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.edit_rule_title, app.label()))
                .setView(scroll)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, null)
                .create();
        dialog.setOnShowListener(ignored ->
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                    Rules.Confirmation initialConfirmation = initial.read();
                    if (initialConfirmation == null) {
                        return;
                    }
                    int returnMinutes = 0;
                    Rules.Confirmation returnConfirmation = null;
                    if (separateReturn.isChecked()) {
                        returnMinutes = readNumber(minutes, Rules.MIN_RETURN_MINUTES,
                                Rules.MAX_RETURN_MINUTES, R.string.short_return_minutes_error);
                        if (returnMinutes == 0) {
                            return;
                        }
                        returnConfirmation = shortReturn.read();
                        if (returnConfirmation == null) {
                            return;
                        }
                    }
                    rules.saveConfirmations(packageName, initialConfirmation,
                            returnMinutes, returnConfirmation);
                    refreshVisibleRule(packageName);
                    dialog.dismiss();
                }));
        dialog.show();
    }

    private EditText numberField(int hint, int value, int maxDigits) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(maxDigits)});
        field.setText(String.valueOf(value));
        return field;
    }

    private int readNumber(EditText field, int min, int max, int error) {
        String input = field.getText().toString();
        int value = input.isEmpty() ? 0 : Integer.parseInt(input);
        if (value < min || value > max) {
            field.setError(getString(error));
            field.requestFocus();
            return 0;
        }
        return value;
    }

    private final class ConfirmationEditor extends LinearLayout {
        private final Spinner selection;
        private final EditText seconds;
        private final EditText phrase;
        private final List<Rules.Mode> modes = new ArrayList<>();
        private final Rules.Confirmation original;

        ConfirmationEditor(boolean shortReturn, Rules.Confirmation original) {
            super(MainActivity.this);
            setOrientation(VERTICAL);
            this.original = original;

            List<String> labels = new ArrayList<>();
            for (Rules.Mode mode : Rules.Mode.values()) {
                if (mode.availableFor(shortReturn)) {
                    modes.add(mode);
                    labels.add(getString(mode.label));
                }
            }
            ArrayAdapter<String> adapter = new ArrayAdapter<>(MainActivity.this,
                    android.R.layout.simple_spinner_item, labels);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            selection = new Spinner(MainActivity.this);
            selection.setId(View.generateViewId());
            selection.setAdapter(adapter);
            selection.setMinimumHeight(dp(48));
            selection.setSelection(modes.indexOf(original.mode()));
            addView(selection);

            seconds = numberField(R.string.wait_input, original.seconds(), 3);
            addView(seconds);
            phrase = new EditText(MainActivity.this);
            phrase.setHint(R.string.text_input);
            phrase.setSingleLine(true);
            phrase.setFilters(new InputFilter[] {new InputFilter.LengthFilter(Rules.MAX_PHRASE)});
            phrase.setText(original.phrase());
            addView(phrase);

            showFields(original.mode());
            selection.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    showFields(modes.get(position));
                }

                @Override public void onNothingSelected(AdapterView<?> parent) {}
            });
        }

        private void showFields(Rules.Mode mode) {
            seconds.setVisibility(mode == Rules.Mode.WAIT ? View.VISIBLE : View.GONE);
            phrase.setVisibility(mode == Rules.Mode.TEXT ? View.VISIBLE : View.GONE);
        }

        Rules.Confirmation read() {
            Rules.Mode mode = modes.get(selection.getSelectedItemPosition());
            int wait = original.seconds();
            String text = original.phrase();
            if (mode == Rules.Mode.WAIT) {
                wait = readNumber(seconds, Rules.MIN_WAIT, Rules.MAX_WAIT, R.string.wait_error);
                if (wait == 0) {
                    return null;
                }
            } else if (mode == Rules.Mode.TEXT) {
                text = phrase.getText().toString().trim();
                if (text.isEmpty()) {
                    phrase.setError(getString(R.string.text_error));
                    phrase.requestFocus();
                    return null;
                }
            }
            return new Rules.Confirmation(mode, wait, text);
        }
    }

    private int dp(int value) {
        return Ui.dp(this, value);
    }

    private LinearLayout.LayoutParams spaced(int gap) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(gap);
        return params;
    }

    private final class AppAdapter extends BaseAdapter {
        List<AppCatalog.App> apps = Collections.emptyList();

        @Override public int getCount() { return apps.size(); }
        @Override public AppCatalog.App getItem(int position) { return apps.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View reused, ViewGroup parent) {
            AppRow row = reused == null ? new AppRow() : (AppRow) reused;
            AppCatalog.App app = getItem(position);
            row.bind(app, position == sections.get(app.section()));
            return row;
        }
    }

    private final class AppRow extends LinearLayout {
        private final TextView heading;
        private final ImageView icon;
        private final LinearLayout details;
        private final TextView name;
        private final TextView summary;
        private final Switch toggle;
        private AppCatalog.App app;

        AppRow() {
            super(MainActivity.this);
            setOrientation(VERTICAL);
            heading = Ui.text(MainActivity.this, "", 14, R.color.accent, true);
            if (Build.VERSION.SDK_INT >= 28) {
                heading.setAccessibilityHeading(true);
            }
            heading.setPadding(0, dp(9), 0, dp(2));
            addView(heading);
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(66));
            addView(row);
            icon = new ImageView(MainActivity.this);
            row.addView(icon, new LinearLayout.LayoutParams(dp(34), dp(34)));
            details = Ui.column(MainActivity.this);
            details.setGravity(Gravity.CENTER_VERTICAL);
            details.setMinimumHeight(dp(58));
            details.setPadding(dp(12), dp(4), dp(5), dp(4));
            name = Ui.text(MainActivity.this, "", 16, R.color.text_main, true);
            summary = Ui.text(MainActivity.this, "", 14, R.color.text_secondary, false);
            details.addView(name);
            details.addView(summary);
            row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
            toggle = new Switch(MainActivity.this);
            toggle.setMinWidth(dp(52));
            toggle.setMinHeight(dp(48));
            row.addView(toggle);
            details.setOnClickListener(view -> editRule(app));
            toggle.setOnCheckedChangeListener((button, checked) -> {
                if (rules.isEnabled(app.packageName()) != checked) {
                    rules.setEnabled(app.packageName(), checked);
                    updateSelectedCount();
                    if (onlyEnabled.isChecked()) {
                        updateList();
                    } else {
                        refreshRule();
                    }
                }
            });
        }

        void bind(AppCatalog.App app, boolean startsSection) {
            heading.setVisibility(startsSection ? View.VISIBLE : View.GONE);
            if (startsSection) {
                heading.setText(String.valueOf(app.section()));
            }
            if (this.app != app) {
                this.app = app;
                icon.setImageDrawable(loadIcon(app));
                name.setText(app.label());
                details.setContentDescription(getString(R.string.configure_app, app.label()));
                toggle.setContentDescription(getString(R.string.app_switch, app.label()));
            }
            refreshRule();
        }

        void refreshRule() {
            boolean enabled = rules.isEnabled(app.packageName());
            String description = enabled
                    ? rules.confirmation(app.packageName(), false).description(MainActivity.this)
                    : getString(R.string.off_summary);
            if (!TextUtils.equals(summary.getText(), description)) {
                summary.setText(description);
            }
            toggle.setChecked(enabled);
        }
    }
}
