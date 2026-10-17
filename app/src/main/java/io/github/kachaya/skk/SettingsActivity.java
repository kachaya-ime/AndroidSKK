package io.github.kachaya.skk;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.Settings;
import android.os.Bundle;
import android.util.Log;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.preference.EditTextPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;

import io.github.kachaya.skk.keyboard.KeyConfig;
import io.github.kachaya.skk.keyboard.LayoutManager;
import io.github.kachaya.skk.keyboard.PhysicalKeyBinding;

/**
 * SKK の動作設定やカスタマイズを行うための設定画面アクティビティです。
 * <p>
 * Android Jetpack の Preference ライブラリを使用しており、入力ルール、表示設定、記号ボタンの定義などの
 * ユーザー設定を管理します。内部の {@link SettingsFragment} および各サブフラグメントが実際の UI 構築を担当します。
 * </p>
 */
public class SettingsActivity extends AppCompatActivity implements
        PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

    /** バックアップ設定を JSON ファイルとして出力するための ActivityResultLauncher。 */
    private final ActivityResultLauncher<String> mBackupLauncher = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/json"),
            this::backupSettings
    );

    /** JSON ファイルから設定を復元するための ActivityResultLauncher。 */
    private final ActivityResultLauncher<String[]> mRestoreLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(),
            this::restoreSettings
    );

    /**
     * アクティビティ生成時の初期化を行います。
     * 設定用のフラグメントを画面に配置し、アクションバーのセットアップを行います。
     *
     * @param savedInstanceState 保存された状態
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.settings_activity);
        if (savedInstanceState == null) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.settings, new SettingsFragment())
                    .commit();
        }
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }

        getSupportFragmentManager().addOnBackStackChangedListener(() -> {
            ActionBar ab = getSupportActionBar();
            if (ab != null) {
                if (getSupportFragmentManager().getBackStackEntryCount() > 0) {
                    ab.setDisplayHomeAsUpEnabled(true);
                } else {
                    ab.setDisplayHomeAsUpEnabled(true);
                    ab.setTitle(R.string.title_activity_settings);
                }
            }
        });
    }

    /**
     * ナビゲーションバーの戻るボタン（アップナビゲーション）が押された際の処理です。
     * バックスタックにフラグメントが存在する場合は前の画面に戻り、なければアクティビティを終了します。
     *
     * @return 遷移を消費した場合は true
     */
    @Override
    public boolean onSupportNavigateUp() {
        if (getSupportFragmentManager().popBackStackImmediate()) {
            return true;
        }
        finish();
        return true;
    }

    /**
     * プレファレンス画面でネストされたサブフラグメントへの遷移が要求された際に呼び出されます。
     * 指定された {@link PreferenceFragmentCompat} をインスタンス化し、バックスタックに追加して画面を切り替えます。
     *
     * @param caller 呼び出し元の PreferenceFragmentCompat
     * @param pref 選択された Preference
     * @return 画面遷移を正常に処理した場合は true
     */
    @Override
    public boolean onPreferenceStartFragment(@NonNull PreferenceFragmentCompat caller, @NonNull Preference pref) {
        final Bundle args = pref.getExtras();
        String fragmentName = pref.getFragment();
        if (fragmentName == null) {
            return false;
        }
        final Fragment fragment = getSupportFragmentManager().getFragmentFactory().instantiate(
                getClassLoader(),
                fragmentName);
        fragment.setArguments(args);
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.settings, fragment)
                .addToBackStack(null)
                .commit();
        if (pref.getTitle() != null && getSupportActionBar() != null) {
            getSupportActionBar().setTitle(pref.getTitle());
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
        return true;
    }

    /**
     * ルート設定画面のフラグメントクラスです。
     * <p>
     * 法的情報ダイアログの表示、アプリバージョンの動的反映、設定のバックアップ・復元、
     * および全設定の初期化処理のイベントハンドラを登録します。
     * </p>
     */
    public static class SettingsFragment extends PreferenceFragmentCompat {

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            InputService.setupDefaultPreferences(getContext());
            setPreferencesFromResource(R.xml.root_preferences, rootKey);

            Preference legalInfoPref = findPreference("legal_info");
            if (legalInfoPref != null) {
                legalInfoPref.setOnPreferenceClickListener(preference -> {
                    if (getActivity() instanceof SettingsActivity) {
                        ((SettingsActivity) getActivity()).showLegalInfoDialog();
                    }
                    return true;
                });
            }

            // アプリバージョンのサマリーに現在のビルド情報を動的に反映
            Preference versionPref = findPreference("app_version");
            if (versionPref != null) {
                versionPref.setSummary(BuildConfig.VERSION_NAME);
            }

            Preference backupPref = findPreference("backup_settings");
            if (backupPref != null) {
                backupPref.setOnPreferenceClickListener(preference -> {
                    if (getActivity() instanceof SettingsActivity) {
                        ((SettingsActivity) getActivity()).mBackupLauncher.launch("skk_backup.json");
                    }
                    return true;
                });
            }

            Preference restorePref = findPreference("restore_settings");
            if (restorePref != null) {
                restorePref.setOnPreferenceClickListener(preference -> {
                    if (getActivity() instanceof SettingsActivity) {
                        ((SettingsActivity) getActivity()).mRestoreLauncher.launch(new String[]{"application/json", "text/plain"});
                    }
                    return true;
                });
            }

            Preference resetPref = findPreference("reset_settings");
            if (resetPref != null) {
                resetPref.setOnPreferenceClickListener(preference -> {
                    new AlertDialog.Builder(requireContext())
                            .setTitle("設定の初期化")
                            .setMessage("すべての設定を初期状態に戻しますか？\n（学習辞書は初期化されません）")
                            .setPositiveButton("初期化", (dialog, which) -> {
                                SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
                                prefs.edit().clear().apply();
                                LayoutManager.clearLayouts(requireContext());
                                InputService.setupDefaultPreferences(requireContext());
                                Toast.makeText(requireContext(), "設定を初期化しました", Toast.LENGTH_SHORT).show();
                                if (getActivity() != null) {
                                    getActivity().recreate();
                                }
                            })
                            .setNegativeButton("キャンセル", null)
                            .show();
                    return true;
                });
            }
        }
    }

    /**
     * 入力・変換設定サブ画面のフラグメントクラスです。
     * <p>
     * 起動時の入力モード、句読点表記（「。」/「．」、「、」/「，」）、半角カタカナ使用の有無、
     * SandS (Space and Shift) 設定などを管理します。
     * </p>
     */
    public static class InputSettingsFragment extends PreferenceFragmentCompat {
        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.preferences_input, rootKey);
        }
    }

    /**
     * 物理キーボード設定サブ画面のフラグメントクラスです。
     * <p>
     * 日英切替キーやモード変更キーのキャプチャ・カスタマイズ、および OS の物理キーボード設定画面の呼び出しを担当します。
     * </p>
     */
    public static class PhysicalKeyboardSettingsFragment extends PreferenceFragmentCompat {

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.preferences_physical_keyboard, rootKey);

            setupKeyPref(PhysicalKeyBinding.KEY_TOGGLE_EN_JP, "日英切り替えキー");
            setupKeyPref(PhysicalKeyBinding.KEY_JAPANESE_MODE, "日本語モード変更キー");
            setupKeyPref(PhysicalKeyBinding.KEY_ENGLISH_MODE, "英語モード変更キー");

            Preference openSystemKeyboardPref = findPreference("open_system_hard_keyboard_settings");
            if (openSystemKeyboardPref != null) {
                openSystemKeyboardPref.setOnPreferenceClickListener(preference -> {
                    openSystemPhysicalKeyboardSettings();
                    return true;
                });
            }

            updateKeyPrefEnabledState();
        }

        /**
         * OSの物理キーボード / キーボード設定画面を開きます。
         * Android 14/15 などの新しい Android OS バージョンや、メーカー独自の端末設定の変更に対応するため、
         * 複数のインテントアクションを優先順にフォールバックしながら試行します。
         */
        private void openSystemPhysicalKeyboardSettings() {
            Context context = requireContext();
            Intent[] candidateIntents = new Intent[] {
                    new Intent(Settings.ACTION_HARD_KEYBOARD_SETTINGS),
                    new Intent("android.settings.KEYBOARD_SETTINGS"), // Android 14+ (API 34+)
                    new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS),
                    new Intent("android.settings.INPUT_METHOD_AND_LANGUAGE_SETTINGS"),
                    new Intent(Settings.ACTION_SETTINGS)
            };

            boolean launched = false;
            for (Intent intent : candidateIntents) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(intent);
                    launched = true;
                    break;
                } catch (Exception e) {
                    // 次のインテントを試行
                }
            }

            if (!launched) {
                Toast.makeText(context, "システム設定画面を開けませんでした", Toast.LENGTH_SHORT).show();
            }
        }

        /**
         * モード切替キー設定カテゴリーの有効状態とサマリーを更新します。
         */
        private void updateKeyPrefEnabledState() {
            PreferenceCategory category = findPreference("category_mode_keys");
            if (category != null) {
                category.setEnabled(true);
                category.setSummary(null);
            }
        }

        /**
         * 指定されたキー設定プレファレンスのサマリーを更新し、クリック時のキーキャプチャダイアログを表示するイベントを設定します。
         *
         * @param prefKey 設定キー文字列
         * @param title ダイアログタイトル
         */
        private void setupKeyPref(String prefKey, String title) {
            setupKeyPref(prefKey, PhysicalKeyBinding.getDefaultSerialized(prefKey), title);
        }

        /**
         * デフォルト値を指定して、キー設定プレファレンスのサマリー更新およびクリックイベントを設定します。
         *
         * @param prefKey 設定キー文字列
         * @param defaultSerialized デフォルトキーバインドのシリアライズ文字列
         * @param title ダイアログタイトル
         */
        private void setupKeyPref(String prefKey, String defaultSerialized, String title) {
            Preference pref = findPreference(prefKey);
            if (pref == null) {
                return;
            }

            Context context = requireContext();
            PhysicalKeyBinding binding = PhysicalKeyBinding.load(context, prefKey);
            pref.setSummary(binding.getDisplayLabel());

            pref.setOnPreferenceClickListener(p -> {
                showKeyCaptureDialog(pref, prefKey, defaultSerialized, title);
                return true;
            });
        }

        /**
         * 物理キーボードのキー入力を検知して新しいキーバインドを設定するためのキャプチャダイアログを表示します。
         *
         * @param pref 対象の Preference
         * @param prefKey 設定キー文字列
         * @param defaultSerialized デフォルト値のシリアライズ文字列
         * @param title ダイアログタイトル
         */
        private void showKeyCaptureDialog(Preference pref, String prefKey, String defaultSerialized, String title) {
            Context context = requireContext();
            PhysicalKeyBinding currentBinding = PhysicalKeyBinding.load(context, prefKey);
            final PhysicalKeyBinding[] capturedBinding = new PhysicalKeyBinding[]{currentBinding};

            View dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_key_capture, null);
            TextView keyLabelText = dialogView.findViewById(R.id.text_captured_key);
            Button buttonClear = dialogView.findViewById(R.id.button_clear);
            Button buttonResetDefault = dialogView.findViewById(R.id.button_reset_default);

            keyLabelText.setText(currentBinding.getDisplayLabel());

            AlertDialog dialog = new AlertDialog.Builder(context)
                    .setTitle(title)
                    .setView(dialogView)
                    .setPositiveButton("保存", (d, which) -> {
                        PhysicalKeyBinding.save(context, prefKey, capturedBinding[0]);
                        pref.setSummary(capturedBinding[0].getDisplayLabel());
                    })
                    .setNegativeButton("キャンセル", null)
                    .create();

            buttonClear.setOnClickListener(v -> {
                PhysicalKeyBinding emptyBinding = new PhysicalKeyBinding(0);
                capturedBinding[0] = emptyBinding;
                keyLabelText.setText(emptyBinding.getDisplayLabel());
            });

            buttonResetDefault.setOnClickListener(v -> {
                PhysicalKeyBinding defaultBinding = PhysicalKeyBinding.deserialize(defaultSerialized);
                capturedBinding[0] = defaultBinding;
                keyLabelText.setText(defaultBinding.getDisplayLabel());
            });

            dialog.setOnKeyListener((d, keyCode, event) -> {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (keyCode == KeyEvent.KEYCODE_BACK && event.getRepeatCount() == 0) {
                        dialog.dismiss();
                        return true;
                    }

                    // 単体の修飾キー（Fnキー, Shift, Ctrl, Alt）押下時は組み合わせキー入力を待つため無視
                    if (keyCode == KeyEvent.KEYCODE_FUNCTION || keyCode == 119
                            || keyCode == KeyEvent.KEYCODE_SHIFT_LEFT || keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT
                            || keyCode == KeyEvent.KEYCODE_CTRL_LEFT || keyCode == KeyEvent.KEYCODE_CTRL_RIGHT
                            || keyCode == KeyEvent.KEYCODE_ALT_LEFT || keyCode == KeyEvent.KEYCODE_ALT_RIGHT) {
                        return true;
                    }

                    int meta = PhysicalKeyBinding.getNormalizedMetaState(event);

                    PhysicalKeyBinding binding = new PhysicalKeyBinding(keyCode, meta);
                    capturedBinding[0] = binding;
                    keyLabelText.setText(binding.getDisplayLabel());
                    return true;
                }
                return false;
            });

            dialog.show();
        }
    }

    /**
     * 表示設定サブ画面のフラグメントクラスです。
     * <p>
     * ▽▼モードインジケータ表示、ツールチップの表示時間および表示位置の設定を管理します。
     * </p>
     */
    public static class DisplaySettingsFragment extends PreferenceFragmentCompat {
        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.preferences_display, rootKey);
        }
    }

    /**
     * 画面キーボード設定サブ画面のフラグメントクラスです。
     * <p>
     * ソフトウェアキーボードの種別（QWERTY、Tablet、ストローク等）、サイズ・寄せ方向、
     * テーマ、バイブレーション、候補表示形式（フローティング/キーボード内）などを管理します。
     * </p>
     */
    public static class KeyboardSettingsFragment extends PreferenceFragmentCompat {
        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.preferences_screen_keyboard, rootKey);
        }
    }

    /**
     * 辞書・学習設定サブ画面のフラグメントクラスです。
     * <p>
     * 変換学習の有効化、候補末尾での辞書登録の動作、ユーザー学習辞書ツールおよび外部 SKK 辞書ツールの呼び出しを管理します。
     * </p>
     */
    public static class DictionarySettingsFragment extends PreferenceFragmentCompat {
        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.preferences_dictionary, rootKey);
        }
    }

    /**
     * Zenz AI 変換設定サブ画面のフラグメントクラスです。
     * <p>
     * モデルファイルのパス、CPUスレッド数、コンテキストサイズ、生成・サンプリングパラメータを管理します。
     * </p>
     */
    public static class ZenzSettingsFragment extends PreferenceFragmentCompat {
        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.preferences_zenz, rootKey);

            bindSummaryWithDescription("zenz_temperature", "出力のランダム性（0.0で確定・安定）", "0.0");
            bindSummaryWithDescription("zenz_top_p", "累積確率による候補絞り込み（上位N%）", "0.90");
            bindSummaryWithDescription("zenz_top_k", "件数による候補絞り込み（上位N件）", "50");
            bindSummaryWithDescription("zenz_threads", "推論に使用するCPUスレッド数", "4");
            bindSummaryWithDescription("zenz_ctx_size", "LLMのコンテキストウィンドウサイズ", "512");
            bindSummaryWithDescription("zenz_max_tokens", "1回の変換で生成する最大トークン数", "16");
            bindSummaryWithDescription("zenz_max_candidates", "ブランチサンプリングで取得する候補数", "3");
        }

        private void bindSummaryWithDescription(String key, String description, String defaultValue) {
            EditTextPreference pref = findPreference(key);
            if (pref != null) {
                pref.setSummaryProvider(preference -> {
                    String value = pref.getText();
                    if (value == null || value.trim().isEmpty()) {
                        value = defaultValue;
                    }
                    return value + " （" + description + "）";
                });
            }
        }
    }

    /**
     * 現在の設定（SharedPreferences およびキーボードレイアウト）を JSON ファイルにバックアップします。
     *
     * @param uri 保存先ファイルの URI
     */
    private void backupSettings(Uri uri) {
        if (uri == null) {
            return;
        }
        try (OutputStream os = getContentResolver().openOutputStream(uri, "wt")) {
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
            Map<String, ?> allEntries = prefs.getAll();
            TreeMap<String, Object> sortedMap = new TreeMap<>();

            for (Map.Entry<String, ?> entry : allEntries.entrySet()) {
                String key = entry.getKey();
                Object value = entry.getValue();

                if (key.endsWith("_normal") || key.endsWith("_shift") || key.endsWith("_symbol") ||
                        key.endsWith("_primary") || key.endsWith("_secondary")) {
                    continue;
                }
                sortedMap.put(key, value);
            }

            for (String key : LayoutManager.getManagedKeys()) {
                String layoutStr = LayoutManager.loadLayout(this, key, null);
                if (layoutStr != null) {
                    sortedMap.put(key, KeyConfig.layoutFromAnyString(layoutStr));
                }
            }

            StringBuilder sb = new StringBuilder();
            sb.append("{\n");
            int count = 0;
            int total = sortedMap.size();
            for (Map.Entry<String, Object> entry : sortedMap.entrySet()) {
                sb.append("  \"").append(entry.getKey()).append("\": ");
                Object val = entry.getValue();
                if (val instanceof KeyConfig[][]) {
                    sb.append(KeyConfig.layoutToJsonString((KeyConfig[][]) val));
                } else if (val instanceof String) {
                    sb.append(JSONObject.quote((String) val));
                } else {
                    sb.append(val);
                }
                if (++count < total) sb.append(",");
                sb.append("\n");
            }
            sb.append("}");

            os.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            Toast.makeText(this, "バックアップを保存しました", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "バックアップの保存に失敗しました: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /**
     * 指定された JSON ファイルから設定およびキーボードレイアウトを復元します。
     *
     * @param uri 読み込み元ファイルの URI
     */
    private void restoreSettings(Uri uri) {
        if (uri == null) {
            return;
        }
        try (InputStream is = getContentResolver().openInputStream(uri);
             BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {

            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }

            JSONObject json = new JSONObject(sb.toString());
            SharedPreferences.Editor editor = PreferenceManager.getDefaultSharedPreferences(this).edit();

            Iterator<String> keys = json.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                Object value = json.get(key);

                if (value instanceof JSONArray) {
                    String jsonStr = value.toString();
                    LayoutManager.saveLayout(this, key, jsonStr);
                } else if (value instanceof Boolean) {
                    editor.putBoolean(key, (Boolean) value);
                } else if (value instanceof Integer) {
                    editor.putInt(key, (Integer) value);
                } else if (value instanceof Long) {
                    editor.putLong(key, (Long) value);
                } else if (value instanceof Float) {
                    editor.putFloat(key, (Float) value);
                } else if (value instanceof String) {
                    editor.putString(key, (String) value);
                }
            }
            editor.putLong(LayoutManager.PREF_LAYOUT_UPDATED, System.currentTimeMillis());
            editor.apply();
            Toast.makeText(this, "設定を復元しました", Toast.LENGTH_SHORT).show();
            recreate();
        } catch (Exception e) {
            Toast.makeText(this, "復元に失敗しました: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /**
     * assets/legal_info.html から法的情報を WebView でダイアログ表示します。
     */
    private void showLegalInfoDialog() {
        WebView webView = new WebView(this);
        webView.loadUrl("file:///android_asset/legal_info.html");

        new AlertDialog.Builder(this)
                .setTitle("法的情報・ライセンス")
                .setView(webView)
                .setPositiveButton("閉じる", null)
                .show();
    }
}
