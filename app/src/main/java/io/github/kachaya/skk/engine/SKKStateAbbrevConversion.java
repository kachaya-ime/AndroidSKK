package io.github.kachaya.skk.engine;

import android.view.KeyEvent;

/**
 * Abbrev モードでの変換候補選択状態（▼）を管理するクラスです。
 * <p>
 * {@link SKKStateAbbrev} で入力された見出し語に基づき、辞書から検索された候補リストの中から
 * ユーザーが目的の単語を選択しているフェーズです。
 * </p>
 */
public enum SKKStateAbbrevConversion implements SKKState {
    /** シングルトンインスタンス。 */
    INSTANCE;

    // --- 状態フラグ ---

    /**
     * この状態が一時的な入力状態（▼）であることを示します。
     *
     * @return 常に true
     */
    @Override
    public boolean isTransient() {
        return true;
    }

    /**
     * 現在、候補リストから選択中（▼）であることを示します。
     *
     * @return 常に true
     */
    @Override
    public boolean isConverting() {
        return true;
    }

    // --- メタ情報 ---

    /**
     * 状態表示シンボルを取得します。
     *
     * @return "▼"
     */
    @Override
    public String getText() {
        return "▼";
    }

    /**
     * この状態ではアイコンを表示しません。
     *
     * @return {@link SKKIcon#NONE}
     */
    @Override
    public SKKIcon getIcon() {
        return SKKIcon.NONE;
    }

    // --- キー入力処理 ---

    /**
     * 変換中のキー入力を処理します。
     * 候補の選択移動や確定などを行います。
     *
     * @param context SKKエンジンのコンテキスト
     * @param code    Unicode コードポイント
     * @return 常に true（イベントを消費）
     */
    @Override
    public boolean processKey(SKKEngine context, int code) {
        switch (code) {
            case ' ':
                context.chooseAdjacentCandidate(true);
                break;
            case '>':
                context.pickCurrentCandidate();
                context.changeState(SKKStateHeadword.INSTANCE);
                StringBuilder headword = context.getHeadword();
                headword.append('>');
                break;
            case 'x':
                context.chooseAdjacentCandidate(false);
                break;
            case 'X':
                context.purgeCurrentCandidate();
                break;
            default:
                context.pickCurrentCandidate();
                context.processKey(code);
                break;
        }
        return true;
    }

    /**
     * Ctrlキーと同時押しのキー入力を処理します。
     * 候補の選択移動や、Ctrl-J による確定などを共通処理として提供します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param action  割り当てられている CtrlAction
     * @return イベントを消費した場合は true
     */
    @Override
    public boolean processShortcutAction(SKKEngine context, ShortcutAction action) {
        switch (action) {
            case CURSOR_DOWN:
                context.chooseCandidate2D(1, 0);
                return true;
            case CURSOR_UP:
                context.chooseCandidate2D(-1, 0);
                return true;
            case CURSOR_RIGHT:
                context.chooseCandidate2D(0, 1);
                return true;
            case CURSOR_LEFT:
                context.chooseCandidate2D(0, -1);
                return true;
            case KANA_KEY:
                context.handleKanaKey();
                return true;
            case CANCEL:
                return handleCancel(context);
            case TOGGLE_KANA:
                context.toggleKana();
                return true;
            case TOGGLE_EN_JP:
                context.toggleEnglishJapanese();
                return true;
            case LAUNCH_SETTINGS:
                context.launchSettings();
                return true;
            case OPEN_EMOJI:
                context.openEmojiPicker();
                return true;
            case INSERT_NEWLINE:
                context.handleEnter();
                context.sendShiftEnter();
                return true;
            case DELETE_CHAR:
                context.handleBackspace();
                return true;
            case FORWARD_DELETE:
            case LINE_START:
            case LINE_END:
            case KILL_LINE:
                return true;
            default:
                break;
        }
        return false;
    }

    /**
     * Tab キーの入力を処理します。候補を選択します。
     *
     * @param context   SKKエンジンのコンテキスト
     * @param isShifted Shift押下中かどうか
     * @return 常に true
     */
    @Override
    public boolean processTab(SKKEngine context, boolean isShifted) {
        context.chooseAdjacentCandidate(!isShifted);
        return true;
    }

    /**
     * Enter キーの入力を処理します。現在の候補を確定します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に true
     */
    @Override
    public boolean processEnter(SKKEngine context) {
        context.pickCurrentCandidate();
        return true;
    }

    /**
     * 方向（DPAD）キーの入力を処理します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param keyCode KeyEvent で定義されているキーコード
     * @return 常に true
     */
    @Override
    public boolean processDpad(SKKEngine context, int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            context.chooseCandidate2D(-1, 0);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            context.chooseCandidate2D(1, 0);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            context.chooseCandidate2D(0, -1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            context.chooseCandidate2D(0, 1);
        }
        return true;
    }

    /**
     * システムの「戻る」ボタン押下時のイベントを処理します。キャンセルとして扱います。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に true
     */
    @Override
    public boolean handleBackKey(SKKEngine context) {
        return handleCancel(context);
    }

    // --- ライフサイクル ---

    @Override
    public void onEnterState(SKKEngine context) {
    }

    @Override
    public void onExitState(SKKEngine context) {
    }

    // --- テキスト入力処理 ---

    @Override
    public boolean processRomajiExtension(SKKEngine context, String text, boolean isUpper) {
        return false;
    }

    /**
     * 変換確定したテキストを処理します。現在の候補を確定した上で次の入力を処理します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param text    入力されたテキスト
     * @param initial 入力に使われた最初の 1 文字
     * @param isUpper 大文字入力（Shift押下）されたかどうか
     */
    @Override
    public void processText(SKKEngine context, String text, char initial, boolean isUpper) {
        context.pickCurrentCandidate();
        SKKStateDirect.INSTANCE.processText(context, text, initial, isUpper);
    }

    @Override
    public void onFinishRomaji(SKKEngine context) {
    }

    // --- 削除・キャンセル ---

    /**
     * バックスペースキーによる削除処理を行います。変換中は何もしません。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に false
     */
    @Override
    public boolean processBackspace(SKKEngine context) {
        return false;
    }

    /**
     * バックスペース前の処理を行います。
     *
     * @param context SKKエンジンのコンテキスト
     */
    @Override
    public void beforeBackspace(SKKEngine context) {
    }

    /**
     * バックスペース処理が実行された後の状態遷移を制御します。
     * 候補選択を中止し、Abbrev 入力状態へ戻ります。
     *
     * @param context SKKエンジンのコンテキスト
     */
    @Override
    public void afterBackspace(SKKEngine context) {
        context.changeState(SKKStateAbbrev.INSTANCE);
    }

    /**
     * 現在の変換候補選択を中断し、Abbrev 入力状態に戻ります。
     * 状態遷移に伴い、候補一覧は自動的に消去されます。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に true
     */
    @Override
    public boolean handleCancel(SKKEngine context) {
        context.changeState(SKKStateAbbrev.INSTANCE);
        return true;
    }

    // --- 確定・モード切替 ---

    /**
     * 現在の未確定入力を強制的に確定させます。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 常に true
     */
    @Override
    public boolean finish(SKKEngine context) {
        context.pickCurrentCandidate();
        return true;
    }

    /**
     * かなモード（ひらがな/カタカナ）をトグルします。
     * 確定させてから Direct モードのトグル処理を呼びます。
     *
     * @param context SKKエンジンのコンテキスト
     */
    @Override
    public void toggleKana(SKKEngine context) {
        context.pickCurrentCandidate();
        SKKStateDirect.INSTANCE.toggleKana(context);
    }

    /**
     * エディタに送信する未確定文字列（候補文字列）を取得します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 変換候補の CharSequence
     */
    @Override
    public CharSequence getComposingText(SKKEngine context) {
        String candidate = context.getCurrentCandidate();
        return context.convertText(candidate);
    }
}
