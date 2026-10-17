package io.github.kachaya.skk.engine;

import android.view.KeyEvent;

/**
 * 後から変換（Ctrl-L / Ctrl-R）時の候補選択状態（▼）を管理するクラスです。
 * <p>
 * 通常の見出し語入力（▽）から開始された変換状態（{@link SKKStateHeadwordConversion}）とは異なり、
 * キャンセルやバックスペース時に見出し語入力状態ではなく直接入力状態（{@link SKKStateDirect}）へ戻り、
 * エディタ上の元の文字列を復元します。
 * </p>
 */
public enum SKKStatePostConversion implements SKKState {
    /** シングルトンインスタンス。 */
    INSTANCE;

    @Override
    public boolean isTransient() {
        return true;
    }

    @Override
    public boolean isConverting() {
        return true;
    }

    @Override
    public String getText() {
        return "▼";
    }

    @Override
    public SKKIcon getIcon() {
        return SKKIcon.NONE;
    }

    @Override
    public boolean processKey(SKKEngine context, int code) {
        switch (code) {
            case ' ':
                context.chooseAdjacentCandidate(true);
                break;
            case 'x':
                context.chooseAdjacentCandidate(false);
                break;
            case 'X':
                context.purgeCurrentCandidate();
                break;
            default:
                // その他のキー入力は現在の候補を確定してから処理
                context.pickCurrentCandidate();
                context.processKey(code);
                break;
        }
        return true;
    }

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
                return handleCancel(context);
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

    @Override
    public boolean processTab(SKKEngine context, boolean isShifted) {
        context.chooseAdjacentCandidate(!isShifted);
        return true;
    }

    @Override
    public boolean processEnter(SKKEngine context) {
        context.pickCurrentCandidate();
        return true;
    }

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

    @Override
    public boolean handleBackKey(SKKEngine context) {
        return handleCancel(context);
    }

    @Override
    public void onEnterState(SKKEngine context) {
    }

    @Override
    public void onExitState(SKKEngine context) {
    }

    @Override
    public boolean processRomajiExtension(SKKEngine context, String text, boolean isUpper) {
        if ("q".equals(text)) {
            context.pickCurrentCandidateAsKatakana(isUpper);
            return true;
        }
        return false;
    }

    @Override
    public void processText(SKKEngine context, String text, char initial, boolean isUpper) {
        context.pickCurrentCandidate();
        SKKStateDirect.INSTANCE.processText(context, text, initial, isUpper);
    }

    @Override
    public void onFinishRomaji(SKKEngine context) {
    }

    @Override
    public boolean processBackspace(SKKEngine context) {
        return handleCancel(context);
    }

    @Override
    public void beforeBackspace(SKKEngine context) {
    }

    @Override
    public void afterBackspace(SKKEngine context) {
        context.reset();
        context.changeState(SKKStateDirect.INSTANCE);
    }

    @Override
    public boolean handleCancel(SKKEngine context) {
        context.reset();
        context.changeState(SKKStateDirect.INSTANCE);
        return true;
    }

    @Override
    public boolean finish(SKKEngine context) {
        context.pickCurrentCandidate();
        return true;
    }

    @Override
    public void toggleKana(SKKEngine context) {
        context.pickCurrentCandidate();
        SKKStateDirect.INSTANCE.toggleKana(context);
    }

    @Override
    public CharSequence getComposingText(SKKEngine context) {
        String candidate = context.getCurrentCandidate();
        return context.convertText(candidate);
    }
}
