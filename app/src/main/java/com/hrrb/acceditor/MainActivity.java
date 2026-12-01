package com.hrrb.acceditor;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.Layout;
import android.view.View;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.widget.EditText;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.TextView;

public class MainActivity extends Activity {

    private View root;
    private TextView titleView;
    private TextView cursorLabel;
    private CursorEditText editor;
    private Button btnMenu;
    private Button btnReadMode;
    private View navRow;
    private Button btnSave;
    private Button btnCut;
    private Button btnCopy;
    private Button btnPaste;
    private Button btnSelectAll;
    private Button btnHome;
    private Button btnUp;
    private Button btnDown;
    private Button btnEnd;
    private Button btnSelToggle;
    private Button btnPrevWord;
    private Button btnPrevChar;
    private Button btnNextChar;
    private Button btnNextWord;

    private static final int KIND_CHAR = 0;
    private static final int KIND_WORD = 1;
    private static final int KIND_OTHER = 2;

    private boolean selecting = false;
    private int anchor = 0;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingAnnounce;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        root = findViewById(R.id.root);
        titleView = findViewById(R.id.titleView);
        cursorLabel = findViewById(R.id.cursorLabel);
        editor = findViewById(R.id.editor);
        btnMenu = findViewById(R.id.btnMenu);
        btnReadMode = findViewById(R.id.btnReadMode);
        navRow = findViewById(R.id.navRow);
        btnSave = findViewById(R.id.btnSave);
        btnCut = findViewById(R.id.btnCut);
        btnCopy = findViewById(R.id.btnCopy);
        btnPaste = findViewById(R.id.btnPaste);
        btnSelectAll = findViewById(R.id.btnSelectAll);
        btnHome = findViewById(R.id.btnHome);
        btnUp = findViewById(R.id.btnUp);
        btnDown = findViewById(R.id.btnDown);
        btnEnd = findViewById(R.id.btnEnd);
        btnSelToggle = findViewById(R.id.btnSelToggle);
        btnPrevWord = findViewById(R.id.btnPrevWord);
        btnPrevChar = findViewById(R.id.btnPrevChar);
        btnNextChar = findViewById(R.id.btnNextChar);
        btnNextWord = findViewById(R.id.btnNextWord);

        if (Build.VERSION.SDK_INT >= 28) {
            titleView.setAccessibilityHeading(true);
        }

        editor.setSelectionListener((start, end) -> updateLabel());

        btnMenu.setOnClickListener(v -> showMenu());
        btnReadMode.setOnClickListener(v -> toggleReadMode());

        btnSave.setOnClickListener(v -> askSaveName());

        btnCut.setOnClickListener(v -> doCut());
        btnCopy.setOnClickListener(v -> doCopy());
        btnPaste.setOnClickListener(v -> doPaste());
        btnSelectAll.setOnClickListener(v -> doSelectAll());

        btnHome.setOnClickListener(v -> moveTo(0, false, KIND_OTHER));
        btnEnd.setOnClickListener(v -> moveTo(editor.length(), true, KIND_OTHER));
        btnUp.setOnClickListener(v -> moveLine(-1));
        btnDown.setOnClickListener(v -> moveLine(1));

        btnSelToggle.setOnClickListener(v -> toggleSelection());
        btnPrevWord.setOnClickListener(v -> moveTo(prevWordPos(cursor()), false, KIND_WORD));
        btnPrevChar.setOnClickListener(v -> moveTo(prevCharPos(cursor()), false, KIND_CHAR));
        btnNextChar.setOnClickListener(v -> moveTo(nextCharPos(cursor()), true, KIND_CHAR));
        btnNextWord.setOnClickListener(v -> moveTo(nextWordPos(cursor()), true, KIND_WORD));

        editor.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateButtons();
            }
        });

        applyLanguage();
        updateButtons();
        updateLabel();

        handleViewIntent(getIntent());
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyLanguage();
        updateLabel();
    }

    // ---------------------------------------------------------------- files

    private static final int REQ_OPEN = 101;
    private static final int REQ_PERM = 102;
    private String pendingSaveName;

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/*", "application/json", "application/xml"});
        try {
            startActivityForResult(i, REQ_OPEN);
        } catch (Exception e) {
            toast(S.t(this, "انتخاب فایل ممکن نشد", "Cannot open the file chooser"));
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_OPEN && res == RESULT_OK && data != null && data.getData() != null) {
            readFile(data.getData());
        }
    }

    private void readFile(Uri uri) {
        String text;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 10 * 1024 * 1024) {
                    toast(S.t(this, "فایل بیش از ده مگابایت است", "File is larger than 10 MB"));
                    return;
                }
            }
            byte[] b = out.toByteArray();
            int off = 0;
            if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) {
                off = 3;
            }
            text = new String(b, off, b.length - off, StandardCharsets.UTF_8);
        } catch (Exception e) {
            toast(S.t(this, "خواندن فایل ممکن نشد", "Could not read the file"));
            return;
        }
        final String content = text;
        if (editor.length() == 0) {
            editor.setText(content);
            editor.setSelection(0);
            fileLoaded();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(S.t(this, "متن موجود است", "Existing text"))
                .setMessage(S.t(this, "در صفحه متن وجود دارد. چه کنم؟", "The editor already has text. What should I do?"))
                .setPositiveButton(S.t(this, "جایگزین متن موجود", "Replace"), (d, w) -> {
                    editor.setText(content);
                    editor.setSelection(0);
                    fileLoaded();
                })
                .setNeutralButton(S.t(this, "افزودن به انتها", "Append"), (d, w) -> {
                    editor.append(content);
                    editor.setSelection(editor.length());
                    fileLoaded();
                })
                .setNegativeButton(S.t(this, "انصراف", "Cancel"), null)
                .show();
    }

    private void fileLoaded() {
        selecting = false;
        updateToggleLabel();
        updateButtons();
        updateLabel();
        editor.requestFocus();
        announce(S.t(this, "فایل بارگذاری شد", "File loaded"));
    }

    private boolean exitAfterSave = false;

    private void askSaveName() {
        askSaveName(false);
    }

    private void askSaveName(final boolean exitAfter) {
        exitAfterSave = exitAfter;
        if (editor.length() == 0) {
            toast(S.t(this, "متنی برای ذخیره نیست", "There is no text to save"));
            return;
        }
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt");
        input.selectAll();
        new AlertDialog.Builder(this)
                .setTitle(S.t(this, "نام فایل", "File name"))
                .setMessage(S.t(this, "ذخیره در پوشه acc-rec", "Saved in the folder acc-rec"))
                .setView(input)
                .setPositiveButton(S.t(this, "ذخیره", "Save"), (d, w) -> {
                    String name = input.getText().toString().trim().replaceAll("[\\\\/:*?\"<>|]", "_");
                    if (name.isEmpty()) {
                        name = "text.txt";
                    }
                    if (!name.contains(".")) {
                        name += ".txt";
                    }
                    if (saveFile(name) && exitAfterSave) {
                        exitAndClear();
                    }
                })
                .setNegativeButton(S.t(this, "انصراف", "Cancel"), null)
                .show();
    }

    private boolean saveFile(String name) {
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingSaveName = name;
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_PERM);
            return false;
        }
        byte[] data = editor.getText().toString().getBytes(StandardCharsets.UTF_8);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/acc-rec");
                Uri uri = getContentResolver().insert(MediaStore.Files.getContentUri("external"), cv);
                if (uri == null) {
                    throw new Exception("insert failed");
                }
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    os.write(data);
                }
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOCUMENTS), "acc-rec");
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new Exception("mkdirs failed");
                }
                File f = new File(dir, name);
                int k = 1;
                while (f.exists()) {
                    int dot = name.lastIndexOf('.');
                    String base = dot > 0 ? name.substring(0, dot) : name;
                    String ext = dot > 0 ? name.substring(dot) : "";
                    f = new File(dir, base + "(" + k++ + ")" + ext);
                }
                try (FileOutputStream os = new FileOutputStream(f)) {
                    os.write(data);
                }
            }
            String msg = S.t(this, "ذخیره شد در پوشه اسناد، acc-rec", "Saved in Documents, acc-rec");
            toast(msg);
            announce(msg);
            return true;
        } catch (Exception e) {
            toast(S.t(this, "ذخیره ممکن نشد", "Could not save the file"));
            return false;
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req == REQ_PERM && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED
                && pendingSaveName != null) {
            if (saveFile(pendingSaveName) && exitAfterSave) {
                exitAndClear();
            }
        } else if (req == REQ_PERM) {
            toast(S.t(this, "اجازه ذخیره داده نشد", "Storage permission denied"));
        }
    }

    private void toast(String m) {
        Toast.makeText(this, m, Toast.LENGTH_LONG).show();
    }

    // ---------------------------------------------------------------- language

    private void showMenu() {
        String[] items = {S.t(this, "انتخاب فایل", "Choose file"),
                S.t(this, "تنظیمات", "Settings")};
        new android.app.AlertDialog.Builder(this)
                .setTitle(S.t(this, "منو", "Menu"))
                .setItems(items, (d, w) -> {
                    if (w == 0) pickFile();
                    else startActivity(new Intent(this, SettingsActivity.class));
                })
                .show();
    }

    private void toggleReadMode() {
        boolean show = navRow.getVisibility() != View.VISIBLE;
        navRow.setVisibility(show ? View.VISIBLE : View.GONE);
        cursorLabel.setVisibility(show ? View.VISIBLE : View.GONE);
        announce(show ? S.t(this, "حالت خواندن روشن شد", "Read mode on")
                : S.t(this, "حالت خواندن خاموش شد", "Read mode off"));
    }

    private void applyLanguage() {
        boolean fa = S.fa(this);
        root.setLayoutDirection(fa ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);

        String name = S.t(this, "ویرایشگر متن دسترس پذیر", "Accessible Text Editor");
        setTitle(name);
        titleView.setText(name);
        btnMenu.setText(S.t(this, "منو", "Menu"));
        btnReadMode.setText(S.t(this, "حالت خواندن", "Read mode"));
        editor.setHint(S.t(this, "متن را اینجا بنویسید", "Type your text here"));

        btnSave.setText(S.t(this, "ذخیره", "Save"));
        btnCut.setText(S.t(this, "برش", "Cut"));
        btnCopy.setText(S.t(this, "کپی", "Copy"));
        btnPaste.setText(S.t(this, "الصاق", "Paste"));
        btnSelectAll.setText(S.t(this, "انتخاب همه", "Select all"));

        btnHome.setText(S.t(this, "ابتدای متن", "Start of text"));
        btnUp.setText(S.t(this, "یک خط بالا", "Line up"));
        btnDown.setText(S.t(this, "یک خط پایین", "Line down"));
        btnEnd.setText(S.t(this, "انتهای متن", "End of text"));

        btnPrevWord.setText(S.t(this, "کلمه قبلی", "Previous word"));
        btnPrevChar.setText(S.t(this, "حرف قبلی", "Previous character"));
        btnNextChar.setText(S.t(this, "حرف بعدی", "Next character"));
        btnNextWord.setText(S.t(this, "کلمه بعدی", "Next word"));
        updateToggleLabel();
    }

    private void updateToggleLabel() {
        if (selecting) {
            btnSelToggle.setText(S.t(this, "پایان انتخاب", "End selection"));
        } else {
            btnSelToggle.setText(S.t(this, "شروع انتخاب", "Start selection"));
        }
    }

    private void updateLabel() {
        int p = cursor();
        int len = editor.length();
        String ch;
        if (p >= len) {
            ch = S.t(this, "انتها", "end of text");
        } else {
            char c = editor.getText().charAt(p);
            if (c == ' ') {
                ch = S.t(this, "فاصله", "space");
            } else if (c == '\n') {
                ch = S.t(this, "خط جدید", "new line");
            } else if (c == '\t') {
                ch = S.t(this, "تب", "tab");
            } else {
                ch = String.valueOf(c);
            }
        }
        int sel = Math.abs(editor.getSelectionEnd() - editor.getSelectionStart());
        cursorLabel.setText(S.t(this, "مکان نما: ", "Cursor position: ") + p
                + S.t(this, "، حرف: ", ", character: ") + ch
                + S.t(this, "، انتخاب: ", ", selected: ") + sel);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleViewIntent(intent);
    }

    private void handleViewIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getData() == null) {
            return;
        }
        readFile(intent.getData());
    }

    @Override
    public void onBackPressed() {
        if (editor.length() == 0) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(S.t(this, "خروج از برنامه", "Exit"))
                .setMessage(S.t(this, "آیا می‌خواهی متن را ذخیره کنی؟ بعد از ذخیره یا انتخاب «ذخیره نکن»، متن از حافظه برنامه پاک می‌شود.",
                        "Do you want to save the text? After saving or choosing Do not save, the text is cleared from memory."))
                .setPositiveButton(S.t(this, "ذخیره", "Save"), (d, w) -> askSaveName(true))
                .setNeutralButton(S.t(this, "ذخیره نکن", "Do not save"), (d, w) -> exitAndClear())
                .setNegativeButton(S.t(this, "انصراف", "Cancel"), null)
                .show();
    }

    private void exitAndClear() {
        editor.setText("");
        finish();
    }

    // ---------------------------------------------------------------- speech

    private void announce(final String text) {
        if (pendingAnnounce != null) {
            handler.removeCallbacks(pendingAnnounce);
        }
        pendingAnnounce = () -> editor.announceForAccessibility(text);
        handler.postDelayed(pendingAnnounce, 150);
    }

    private String startText() {
        return S.t(this, "ابتدای متن", "Start of text");
    }

    private String endText() {
        return S.t(this, "انتهای متن", "End of text");
    }

    private String charText(int pos) {
        CharSequence t = editor.getText();
        if (pos >= t.length()) {
            return endText();
        }
        int cp = Character.codePointAt(t, pos);
        if (cp == ' ' || cp == 0x00A0) {
            return S.t(this, "فاصله", "Space");
        }
        if (cp == '\n') {
            return S.t(this, "خط جدید", "New line");
        }
        if (cp == '\t') {
            return S.t(this, "تب", "Tab");
        }
        if (cp == 0x200C) {
            return S.t(this, "نیم‌فاصله", "Zero width non joiner");
        }
        return new String(Character.toChars(cp));
    }

    /** While the text area is empty only Paste is active. */
    private void updateButtons() {
        boolean has = editor.length() > 0;
        Button[] others = {btnCut, btnCopy, btnSelectAll, btnHome, btnUp, btnDown, btnEnd,
                btnSelToggle, btnPrevWord, btnPrevChar, btnNextChar, btnNextWord};
        for (Button b : others) {
            b.setEnabled(has);
        }
        btnPaste.setEnabled(true);
        if (!has && selecting) {
            selecting = false;
            updateToggleLabel();
        }
    }

    /** The word that starts at, or right after, the given position. */
    private String wordText(int pos) {
        CharSequence t = editor.getText();
        int n = t.length();
        if (pos >= n) {
            return endText();
        }
        int start;
        if (isWs(t.charAt(pos))) {
            int i = pos;
            while (i < n && isWs(t.charAt(i))) {
                i++;
            }
            if (i >= n) {
                return endText();
            }
            start = i;
        } else {
            start = pos;
            while (start > 0 && !isWs(t.charAt(start - 1))) {
                start--;
            }
        }
        int end = start;
        while (end < n && !isWs(t.charAt(end))) {
            end++;
        }
        return t.subSequence(start, end).toString();
    }

    /** Text describing the part of the document between a and b (a < b). */
    private String segmentText(int a, int b, int kind) {
        int count = b - a;
        if (kind == KIND_OTHER || count > 200) {
            return S.t(this, count + " حرف", count + " characters");
        }
        if (kind == KIND_CHAR) {
            return charText(a);
        }
        String w = editor.getText().subSequence(a, b).toString().trim();
        if (w.isEmpty()) {
            return charText(a);
        }
        return w;
    }

    // ---------------------------------------------------------------- movement

    private int cursor() {
        return Math.max(0, editor.getSelectionEnd());
    }

    private static boolean isWs(char c) {
        return Character.isWhitespace(c) || c == ' ';
    }

    private int prevCharPos(int p) {
        if (p <= 0) {
            return 0;
        }
        CharSequence t = editor.getText();
        if (p >= 2 && Character.isLowSurrogate(t.charAt(p - 1)) && Character.isHighSurrogate(t.charAt(p - 2))) {
            return p - 2;
        }
        return p - 1;
    }

    private int nextCharPos(int p) {
        CharSequence t = editor.getText();
        if (p >= t.length()) {
            return t.length();
        }
        return p + Character.charCount(Character.codePointAt(t, p));
    }

    private int prevWordPos(int p) {
        CharSequence t = editor.getText();
        int i = Math.min(p, t.length());
        while (i > 0 && isWs(t.charAt(i - 1))) {
            i--;
        }
        while (i > 0 && !isWs(t.charAt(i - 1))) {
            i--;
        }
        return i;
    }

    private int nextWordPos(int p) {
        CharSequence t = editor.getText();
        int n = t.length();
        int i = p;
        while (i < n && !isWs(t.charAt(i))) {
            i++;
        }
        while (i < n && isWs(t.charAt(i))) {
            i++;
        }
        return i;
    }

    private void moveLine(int delta) {
        Layout layout = editor.getLayout();
        if (layout == null) {
            return;
        }
        int p = cursor();
        int target = layout.getLineForOffset(p) + delta;
        int newPos;
        if (target < 0) {
            newPos = 0;
        } else if (target >= layout.getLineCount()) {
            newPos = editor.length();
        } else {
            float x = layout.getPrimaryHorizontal(p);
            newPos = layout.getOffsetForHorizontal(target, x);
        }
        moveTo(newPos, delta > 0, KIND_OTHER);
    }

    /** Moves the cursor without letting the EditText speak its own selection event. */
    private void setSel(int start, int end) {
        editor.setSuppressSelectionEvents(true);
        try {
            if (start == end) {
                editor.setSelection(start);
            } else {
                editor.setSelection(start, end);
            }
        } finally {
            editor.setSuppressSelectionEvents(false);
        }
    }

    private void moveTo(int target, boolean forward, int kind) {
        int len = editor.length();
        int old = cursor();
        int pos = Math.max(0, Math.min(target, len));
        if (selecting) {
            anchor = Math.max(0, Math.min(anchor, len));
            setSel(anchor, pos);
        } else {
            setSel(pos, pos);
        }
        updateLabel();

        // Speech works in every state. The EditText's own selection speech is
        // suppressed in setSel(), so each move is read exactly once, by the app.
        if (pos == old) {
            announce(forward ? endText() : startText());
            return;
        }
        if (!selecting) {
            announce(kind == KIND_WORD ? wordText(pos) : charText(pos));
            return;
        }
        int a = Math.min(old, pos);
        int b = Math.max(old, pos);
        boolean shrinking = Math.abs(pos - anchor) < Math.abs(old - anchor);
        String prefix = shrinking ? S.t(this, "لغو انتخاب ", "Unselected ") : "";
        announce(prefix + segmentText(a, b, kind));
    }

    // ---------------------------------------------------------------- selection

    private void toggleSelection() {
        selecting = !selecting;
        if (selecting) {
            anchor = cursor();
            setSel(anchor, anchor);
            announce(S.t(this, "شروع انتخاب", "Selection started"));
        } else {
            int count = Math.abs(editor.getSelectionEnd() - editor.getSelectionStart());
            announce(S.t(this, "پایان انتخاب، " + count + " حرف انتخاب شد",
                    "Selection ended, " + count + " characters selected"));
        }
        updateToggleLabel();
    }

    private void endSelectionMode() {
        selecting = false;
        updateToggleLabel();
    }

    private int selStart() {
        return Math.max(0, Math.min(editor.getSelectionStart(), editor.getSelectionEnd()));
    }

    private int selEnd() {
        return Math.max(0, Math.max(editor.getSelectionStart(), editor.getSelectionEnd()));
    }

    /** Tells the screen reader that the editor text changed, so it drops any old copy. */
    private void refreshEditorNode() {
        if (editor.getParent() != null) {
            editor.getParent().notifySubtreeAccessibilityStateChanged(
                    editor, editor, AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT);
        }
    }

    // ---------------------------------------------------------------- clipboard

    private ClipboardManager clipboard() {
        return (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
    }

    private void doCopy() {
        int s = selStart();
        int e = selEnd();
        if (s == e) {
            announce(S.t(this, "متنی انتخاب نشده است", "Nothing is selected"));
            return;
        }
        String text = editor.getText().subSequence(s, e).toString();
        clipboard().setPrimaryClip(ClipData.newPlainText("text", text));
        announce(S.t(this, "کپی شد", "Copied"));
    }

    private void doCut() {
        int s = selStart();
        int e = selEnd();
        if (s == e) {
            announce(S.t(this, "متنی انتخاب نشده است", "Nothing is selected"));
            return;
        }
        Editable ed = editor.getText();
        String text = ed.subSequence(s, e).toString();
        clipboard().setPrimaryClip(ClipData.newPlainText("text", text));
        editor.setSuppressSelectionEvents(true);
        try {
            ed.delete(s, e);
        } finally {
            editor.setSuppressSelectionEvents(false);
        }
        setSel(Math.min(s, editor.length()), Math.min(s, editor.length()));
        refreshEditorNode();
        endSelectionMode();
        updateLabel();
        announce(S.t(this, "برش انجام شد", "Cut"));
    }

    private void doPaste() {
        ClipData clip = clipboard().getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            announce(S.t(this, "حافظه موقت خالی است", "Clipboard is empty"));
            return;
        }
        CharSequence text = clip.getItemAt(0).coerceToText(this);
        if (text == null || text.length() == 0) {
            announce(S.t(this, "حافظه موقت خالی است", "Clipboard is empty"));
            return;
        }
        int s = selStart();
        int e = selEnd();
        editor.setSuppressSelectionEvents(true);
        try {
            editor.getText().replace(s, e, text);
        } finally {
            editor.setSuppressSelectionEvents(false);
        }
        int np = Math.min(s + text.length(), editor.length());
        setSel(np, np);
        refreshEditorNode();
        endSelectionMode();
        updateLabel();
        announce(S.t(this, "الصاق شد", "Pasted"));
    }

    private void doSelectAll() {
        int len = editor.length();
        if (len == 0) {
            announce(S.t(this, "متنی وجود ندارد", "There is no text"));
            return;
        }
        anchor = 0;
        setSel(0, len);
        endSelectionMode();
        updateLabel();
        announce(S.t(this, "همه متن انتخاب شد، " + len + " حرف",
                "All text selected, " + len + " characters"));
    }
}
