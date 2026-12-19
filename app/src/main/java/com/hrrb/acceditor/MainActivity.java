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
import android.view.MotionEvent;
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
import java.net.URLConnection;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import com.googlecode.tesseract.android.TessBaseAPI;

public class MainActivity extends Activity {

    private View root;
    private TextView titleView;
    private CursorEditText editor;
    private Button btnMenu;
    private Button btnReadMode;
    private Button btnTranslate;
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
    private Button btnDelete;
    private Button btnPrevWord;
    private Button btnPrevChar;
    private Button btnNextChar;
    private Button btnNextWord;
    private TextView lblPrevChar;
    private TextView lblCurrChar;
    private TextView lblNextChar;

    private static final int KIND_CHAR = 0;
    private static final int KIND_WORD = 1;
    private static final int KIND_OTHER = 2;
    private static final int KIND_LINE = 3;

    private boolean selecting = false;
    private int anchor = 0;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingAnnounce;

    private void log(String msg) {
        try {
            File logFile = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "acceditor_debug.txt");
            FileOutputStream fos = new FileOutputStream(logFile, true);
            String timestamp = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
            String line = timestamp + " " + msg + "\n";
            fos.write(line.getBytes());
            fos.close();
        } catch (Exception e) {
            // Ignore logging errors
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        root = findViewById(R.id.root);
        titleView = findViewById(R.id.titleView);
        editor = findViewById(R.id.editor);
        btnMenu = findViewById(R.id.btnMenu);
        btnReadMode = findViewById(R.id.btnReadMode);
        btnTranslate = findViewById(R.id.btnTranslate);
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
        btnDelete = findViewById(R.id.btnDelete);
        btnPrevWord = findViewById(R.id.btnPrevWord);
        btnPrevChar = findViewById(R.id.btnPrevChar);
        btnNextChar = findViewById(R.id.btnNextChar);
        btnNextWord = findViewById(R.id.btnNextWord);
        lblPrevChar = findViewById(R.id.lblPrevChar);
        lblCurrChar = findViewById(R.id.lblCurrChar);
        lblNextChar = findViewById(R.id.lblNextChar);

        if (Build.VERSION.SDK_INT >= 28) {
            titleView.setAccessibilityHeading(true);
        }

        editor.setSelectionListener((start, end) -> updateLabel());

        btnMenu.setOnClickListener(v -> showMenu());
        btnReadMode.setOnClickListener(v -> showReadMode());
        btnTranslate.setOnClickListener(v -> showTranslateDialog());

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
        setAutoRepeat(btnDelete, this::deleteForward);
        setAutoRepeat(btnPrevWord, () -> moveTo(prevWordPos(cursor()), false, KIND_WORD));
        setAutoRepeat(btnPrevChar, () -> moveTo(prevCharPos(cursor()), false, KIND_CHAR));
        setAutoRepeat(btnNextChar, () -> moveTo(nextCharPos(cursor()), true, KIND_CHAR));
        setAutoRepeat(btnNextWord, () -> moveTo(nextWordPos(cursor()), true, KIND_WORD));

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

        // Initialize PDFBox
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(getApplicationContext());

        // Android TTS is intentionally bypassed during accessibility testing.
        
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
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/*", "application/json", "application/xml", "application/pdf", "image/*"});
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
            String mimeType = getContentResolver().getType(uri);
            
            if (mimeType != null && mimeType.contains("pdf")) {
                if (aiActive()) {
                    android.app.ProgressDialog pd = android.app.ProgressDialog.show(this, S.t(this, "در حال تبدیل", "Converting"), S.t(this, "لطفا صبر کنید...", "Please wait..."), true, false);
                    new Thread(() -> {
                        try {
                            String extracted = extractTextFromPdf(b);
                            if (extracted == null || extracted.trim().isEmpty()) extracted = "[No embedded text found; this PDF may be scanned.]";
                            String result = aiRequest(pref(S.KEY_AI_BASE_URL, S.DEFAULT_AI_BASE_URL), pref(S.KEY_AI_MODEL, S.DEFAULT_AI_MODEL), pref(S.KEY_AI_API_KEY, ""), "Cleanly transcribe and preserve all text from this PDF. Return only the transcription:\n" + extracted);
                            runOnUiThread(() -> { pd.dismiss(); handleExtractedText(result); });
                        } catch (Exception e) {
                            String local = extractTextFromPdf(b);
                            runOnUiThread(() -> { pd.dismiss(); if (local != null && !local.trim().isEmpty()) handleExtractedText(local); else rawDialog("AI PDF error", e.toString()); });
                        }
                    }).start();
                } else handleExtractedText(extractTextFromPdf(b));
            } else if (mimeType != null && mimeType.contains("image")) {
                if (aiActive()) extractImageWithAi(b); else extractTextFromImage(b);
            } else {
                // Try as plain text
                int off = 0;
                if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) {
                    off = 3;
                }
                String text = new String(b, off, b.length - off, StandardCharsets.UTF_8);
                handleExtractedText(text);
            }
        } catch (Exception e) {
            toast(S.t(this, "خواندن فایل ممکن نشد", "Could not read the file"));
        }
    }

    private void handleExtractedText(String text) {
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

    private String extractTextFromPdf(byte[] data) {
        try {
            com.tom_roush.pdfbox.pdmodel.PDDocument doc = com.tom_roush.pdfbox.pdmodel.PDDocument.load(data);
            com.tom_roush.pdfbox.text.PDFTextStripper stripper = new com.tom_roush.pdfbox.text.PDFTextStripper();
            String text = stripper.getText(doc);
            doc.close();
            
            if (text == null || text.trim().isEmpty()) {
                return S.t(this, "متن از PDF استخراج نشد.", "No text could be extracted from PDF.");
            }
            return text.trim();
        } catch (Exception e) {
            return S.t(this, "خطا در خواندن PDF: ", "Error reading PDF: ") + e.getMessage();
        }
    }

    /** Clean common Persian OCR spacing and punctuation errors without changing line indentation. */
    private static String postProcessOcrText(String text) {
        if (text == null) {
            return null;
        }
        text = text.replaceAll("(?<=[0-9\\u06F0-\\u06F9])(?=[\\u0600-\\u06FF])", " ");
        text = text.replaceAll("(?<=[\\u0600-\\u06FF])(?=[0-9\\u06F0-\\u06F9])", " ");
        text = text.replaceAll("([\\u0600-\\u06FF0-9])»([\\u0600-\\u06FF0-9])", "$1، $2");
        text = text.replace('»', '،').replace('«', '،');
        return text;
    }

    private void extractImageWithAi(byte[] data) {
        android.app.ProgressDialog pd = android.app.ProgressDialog.show(this, S.t(this, "در حال تبدیل", "Converting"), S.t(this, "لطفا صبر کنید...", "Please wait..."), true, false);
        new Thread(() -> {
            try {
                Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
                if (bitmap == null) throw new Exception("Invalid image");
                ByteArrayOutputStream encoded = new ByteArrayOutputStream();
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, encoded);
                bitmap.recycle();
                String base64 = android.util.Base64.encodeToString(encoded.toByteArray(), android.util.Base64.NO_WRAP);
                String result = aiVisionRequest(pref(S.KEY_AI_BASE_URL, S.DEFAULT_AI_BASE_URL), pref(S.KEY_AI_MODEL, S.DEFAULT_AI_MODEL), pref(S.KEY_AI_API_KEY, ""), base64);
                runOnUiThread(() -> { pd.dismiss(); handleExtractedText(result); });
            } catch (Exception e) {
                runOnUiThread(() -> { pd.dismiss(); extractTextFromImage(data); });
            }
        }).start();
    }

    private String aiVisionRequest(String base, String model, String key, String image) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection)new java.net.URL(base.replaceAll("/+$","")+"/chat/completions").openConnection();
        c.setRequestMethod("POST"); c.setConnectTimeout(20000); c.setReadTimeout(90000); c.setDoOutput(true);
        c.setRequestProperty("Content-Type","application/json"); if(!key.isEmpty()) c.setRequestProperty("Authorization","Bearer "+key);
        org.json.JSONObject body=new org.json.JSONObject(); body.put("model",model); org.json.JSONArray msgs=new org.json.JSONArray(); org.json.JSONObject msg=new org.json.JSONObject(); msg.put("role","user");
        org.json.JSONArray content=new org.json.JSONArray(); org.json.JSONObject textPart=new org.json.JSONObject(); textPart.put("type","text"); textPart.put("text","Extract all text from this image completely and accurately in Persian/English. Return only the transcription."); content.put(textPart);
        org.json.JSONObject imageUrl=new org.json.JSONObject(); imageUrl.put("url","data:image/jpeg;base64,"+image); org.json.JSONObject imagePart=new org.json.JSONObject(); imagePart.put("type","image_url"); imagePart.put("image_url",imageUrl); content.put(imagePart); msg.put("content",content); msgs.put(msg); body.put("messages",msgs);
        try(OutputStream os=c.getOutputStream()){os.write(body.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        int code=c.getResponseCode(); InputStream is=code>=400?c.getErrorStream():c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream(); byte[] buf=new byte[4096]; int n; while((n=is.read(buf))!=-1)out.write(buf,0,n); String raw=out.toString("UTF-8"); if(code>=400)throw new Exception("HTTP "+code+"\n"+raw); return new org.json.JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content");
    }

    private void extractTextFromImage(byte[] data) {
        android.app.ProgressDialog pd = android.app.ProgressDialog.show(this, S.t(this, "در حال تبدیل", "Converting"), S.t(this, "لطفا صبر کنید...", "Please wait..."), true, false);
        new Thread(() -> {
            try {
                Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
                if (bitmap == null) {
                    runOnUiThread(() -> { pd.dismiss(); toast(S.t(this, "تصویر نامعتبر است", "Invalid image")); });
                    return;
                }

                if (!tessInitialized) {
                    initTesseract();
                }

                if (tessApi == null || !tessInitialized) {
                    runOnUiThread(() -> { pd.dismiss(); toast(S.t(this, "OCR راه‌اندازی نشد", "OCR initialization failed")); });
                    bitmap.recycle();
                    return;
                }

                tessApi.setImage(bitmap);
                
                String text = postProcessOcrText(tessApi.getUTF8Text());
                tessApi.clear();
                bitmap.recycle();

                if (text == null || text.trim().isEmpty()) {
                    runOnUiThread(() -> { pd.dismiss(); toast(S.t(this, "متنی در تصویر یافت نشد", "No text found in image")); });
                } else {
                    runOnUiThread(() -> { pd.dismiss(); handleExtractedText(text); });
                }
            } catch (Exception e) {
                String errMsg = S.t(this, "خطا در خواندن متن از تصویر:\n", "Error reading text from image:\n") + e.toString();
                runOnUiThread(() -> {
                    pd.dismiss();
                    new android.app.AlertDialog.Builder(this)
                            .setTitle(S.t(this, "خطا", "Error"))
                            .setMessage(errMsg)
                            .setPositiveButton(S.t(this, "باشه", "OK"), null)
                            .show();
                });
            }
        }).start();
    }

    private void showUrlDialog() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("https://example.com");
        
        new AlertDialog.Builder(this)
                .setTitle(S.t(this, "دریافت صفحه وب", "Fetch web page"))
                .setMessage(S.t(this, "URL صفحه را وارد کنید", "Enter the URL of the page"))
                .setView(input)
                .setPositiveButton(S.t(this, "دریافت", "Fetch"), (d, w) -> {
                    String url = input.getText().toString().trim();
                    if (!url.isEmpty()) {
                        fetchWebContent(url);
                    }
                })
                .setNegativeButton(S.t(this, "انصراف", "Cancel"), null)
                .show();
    }

    private void fetchWebContent(String url) {
        new Thread(() -> {
            try {
                java.net.URL u = new java.net.URL(url);
                java.net.URLConnection conn = u.openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                    StringBuilder html = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) {
                        html.append(line).append("\n");
                    }
                    
                    String text = extractTextFromHtml(html.toString());
                    runOnUiThread(() -> {
                        final String content = text;
                        if (editor.length() == 0) {
                            editor.setText(content);
                            editor.setSelection(0);
                            fileLoaded();
                            return;
                        }
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle(S.t(MainActivity.this, "متن موجود است", "Existing text"))
                                .setMessage(S.t(MainActivity.this, "در صفحه متن وجود دارد. چه کنم؟", "The editor already has text. What should I do?"))
                                .setPositiveButton(S.t(MainActivity.this, "جایگزین متن موجود", "Replace"), (d, w) -> {
                                    editor.setText(content);
                                    editor.setSelection(0);
                                    fileLoaded();
                                })
                                .setNeutralButton(S.t(MainActivity.this, "افزودن به انتها", "Append"), (d, w) -> {
                                    editor.append(content);
                                    editor.setSelection(editor.length());
                                    fileLoaded();
                                })
                                .setNegativeButton(S.t(MainActivity.this, "انصراف", "Cancel"), null)
                                .show();
                    });
                }
            } catch (Exception e) {
                runOnUiThread(() -> toast(S.t(MainActivity.this, "خطا در دریافت صفحه: " + e.getMessage(), "Error fetching page: " + e.getMessage())));
            }
        }).start();
    }

    private String extractTextFromHtml(String html) {
        // Simple HTML to text extraction
        String text = html;
        
        // Remove script and style tags
        text = text.replaceAll("(?i)<script[^>]*>.*?</script>", "");
        text = text.replaceAll("(?i)<style[^>]*>.*?</style>", "");
        
        // Remove HTML tags
        text = text.replaceAll("<[^>]*>", "");
        
        // Decode HTML entities
        text = text.replace("&nbsp;", " ");
        text = text.replace("&amp;", "&");
        text = text.replace("&lt;", "<");
        text = text.replace("&gt;", ">");
        text = text.replace("&quot;", "\"");
        text = text.replace("&#39;", "'");
        
        // Clean up whitespace
        text = text.replaceAll("\s+", " ");
        text = text.trim();
        
        if (text.isEmpty()) {
            return S.t(this, "متن از صفحه استخراج نشد.", "No text could be extracted from the page.");
        }
        
        return text;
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
                S.t(this, "دریافت صفحه وب", "Fetch web page"),
                S.t(this, "زبان", "Language"),
                S.t(this, "راهنما", "Help"), "اطلاعات هوش مصنوعی"};
        new AlertDialog.Builder(this)
                .setTitle(S.t(this, "منو", "Menu"))
                .setItems(items, (d, w) -> {
                    if (w == 0) pickFile();
                    else if (w == 1) showUrlDialog();
                    else if (w == 2) showLanguage();
                    else if (w == 3) showHelp();
                    else showAiSettings();
                })
                .setNegativeButton(S.t(this, "بستن", "Close"), null)
                .show();
    }

    private boolean aiActive() { return S.prefs(this).getBoolean(S.KEY_AI_ENABLED, false); }
    private String pref(String k, String def) { return S.prefs(this).getString(k, def); }
    private void showAiSettings() {
        android.widget.LinearLayout box = new android.widget.LinearLayout(this); box.setOrientation(1); box.setPadding(24,8,24,8);
        EditText base = new EditText(this); base.setSingleLine(true); base.setHint("Base URL"); base.setText(pref(S.KEY_AI_BASE_URL,S.DEFAULT_AI_BASE_URL)); box.addView(base);
        EditText model = new EditText(this); model.setSingleLine(true); model.setHint("Model (OCR/PDF)"); model.setText(pref(S.KEY_AI_MODEL,S.DEFAULT_AI_MODEL)); box.addView(model);
        EditText modelTranslate = new EditText(this); modelTranslate.setSingleLine(true); modelTranslate.setHint("Model (Translation, optional)"); modelTranslate.setText(pref(S.KEY_AI_MODEL_TRANSLATE,"")); box.addView(modelTranslate);
        EditText key = new EditText(this); key.setSingleLine(true); key.setHint("API Key"); key.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD); key.setText(pref(S.KEY_AI_API_KEY,"")); box.addView(key);
        android.widget.CheckBox active = new android.widget.CheckBox(this); active.setText("AI Active"); active.setChecked(aiActive()); box.addView(active);
        Button test = new Button(this); test.setText("امتحان کلید API"); box.addView(test);
        test.setOnClickListener(v -> {
            String b=base.getText().toString().trim(), m=model.getText().toString().trim(), mt=modelTranslate.getText().toString().trim(), k=key.getText().toString();
            test.setEnabled(false);
            new Thread(() -> {
                StringBuilder report=new StringBuilder();
                // Test primary model
                try { String r=aiRequest(b,m,k,"ping"); report.append("Primary Model (").append(m).append("):\nAPI key validation: SUCCESS\nModel availability: SUCCESS\n\nRaw response:\n").append(r).append("\n\n"); }
                catch(Exception e) { report.append("Primary Model (").append(m).append("):\nAPI key validation / model availability: FAILED\n\nRaw response / error:\n").append(e.toString()).append("\n\n"); }
                // Test translation model if provided
                if(!mt.trim().isEmpty()) {
                    try { String r=aiRequest(b,mt,k,"ping"); report.append("Translation Model (").append(mt).append("):\nAPI key validation: SUCCESS\nModel availability: SUCCESS\n\nRaw response:\n").append(r); }
                    catch(Exception e) { report.append("Translation Model (").append(mt).append("):\nAPI key validation / model availability: FAILED\n\nRaw response / error:\n").append(e.toString()); }
                }
                String result=report.toString(); runOnUiThread(() -> { test.setEnabled(true); rawDialog("نتیجهٔ آزمون کلید و مدل",result); });
            }).start();
        });
        new AlertDialog.Builder(this).setTitle("اطلاعات هوش مصنوعی").setView(box).setPositiveButton("ذخیره",(d,w)-> S.prefs(this).edit().putString(S.KEY_AI_BASE_URL,base.getText().toString().trim()).putString(S.KEY_AI_MODEL,model.getText().toString().trim()).putString(S.KEY_AI_MODEL_TRANSLATE,modelTranslate.getText().toString().trim()).putString(S.KEY_AI_API_KEY,key.getText().toString()).putBoolean(S.KEY_AI_ENABLED,active.isChecked()).apply()).setNegativeButton("بستن",null).show();
    }
    private void rawDialog(String title,String msg) { new AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("باشه",null).show(); }
    private String aiRequest(String base,String model,String key,String prompt) throws Exception {
        java.net.HttpURLConnection c=(java.net.HttpURLConnection)new java.net.URL(base.replaceAll("/+$","")+"/chat/completions").openConnection(); c.setRequestMethod("POST"); c.setConnectTimeout(20000); c.setReadTimeout(60000); c.setDoOutput(true); c.setRequestProperty("Content-Type","application/json"); if(!key.isEmpty()) c.setRequestProperty("Authorization","Bearer "+key);
        org.json.JSONObject body=new org.json.JSONObject(); body.put("model",model); org.json.JSONArray msgs=new org.json.JSONArray(); org.json.JSONObject m=new org.json.JSONObject(); m.put("role","user"); m.put("content",prompt); msgs.put(m); body.put("messages",msgs); try(OutputStream os=c.getOutputStream()){os.write(body.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));} int code=c.getResponseCode(); InputStream is=code>=400?c.getErrorStream():c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream(); byte[] buf=new byte[4096]; int n; while((n=is.read(buf))!=-1)out.write(buf,0,n); String raw=out.toString("UTF-8"); if(code>=400)throw new Exception("HTTP "+code+"\n"+raw); return new org.json.JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content");
    }
    private void showTranslateDialog() {
        android.widget.LinearLayout box=new android.widget.LinearLayout(this); box.setOrientation(1); String[] langs={"فارسی","انگلیسی"}; 
        TextView lblFrom=new TextView(this); lblFrom.setText(S.t(this,"از:","From:")); box.addView(lblFrom);
        android.widget.Spinner from=new android.widget.Spinner(this); android.widget.ArrayAdapter<String> a=new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_item,langs); a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); from.setAdapter(a); box.addView(from);
        TextView lblTo=new TextView(this); lblTo.setText(S.t(this,"به:","To:")); box.addView(lblTo);
        android.widget.Spinner to=new android.widget.Spinner(this); to.setAdapter(a); to.setSelection(1); box.addView(to);
        new AlertDialog.Builder(this).setTitle("ترجمه").setView(box).setPositiveButton("ترجمه",(d,w)->{ String text=editor.getText().toString(); String src=from.getSelectedItemPosition()==0?"Persian":"English", dst=to.getSelectedItemPosition()==0?"Persian":"English"; if(aiActive()) { String translateModel=pref(S.KEY_AI_MODEL_TRANSLATE,S.DEFAULT_AI_MODEL_TRANSLATE); if(translateModel.trim().isEmpty()) translateModel=S.DEFAULT_AI_MODEL_TRANSLATE; final String finalModel=translateModel; new Thread(()->{try{String out=aiRequest(pref(S.KEY_AI_BASE_URL,S.DEFAULT_AI_BASE_URL),finalModel,pref(S.KEY_AI_API_KEY,""),"Translate from "+src+" to "+dst+". Return only the translation:\n"+text); runOnUiThread(()->{editor.setText(out);editor.setSelection(0);});}catch(Exception e){runOnUiThread(()->rawDialog("خطا",e.toString()));}}).start(); } else { try { String u="https://translate.google.com/?sl="+(src.equals("Persian")?"fa":"en")+"&tl="+(dst.equals("Persian")?"fa":"en")+"&text="+java.net.URLEncoder.encode(text,"UTF-8"); startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(u))); }catch(Exception e){toast(e.toString());} } }).setNegativeButton("انصراف",null).show();
    }

    private void showLanguage() {
        String[] names = {"فارسی", "English"};
        new AlertDialog.Builder(this)
                .setTitle(S.t(this, "زبان", "Language"))
                .setSingleChoiceItems(names, S.fa(this) ? 0 : 1, (d, w) -> {
                    S.prefs(this).edit().putString(S.KEY_LANG, w == 1 ? "en" : "fa").apply();
                    d.dismiss();
                    applyLanguage();
                    updateLabel();
                })
                .setNegativeButton(S.t(this, "بستن", "Close"), null)
                .show();
    }

    private String loadHelp() {
        String file = S.fa(this) ? "help_fa.txt" : "help_en.txt";
        try (java.io.BufferedReader r = new java.io.BufferedReader(
                new java.io.InputStreamReader(getAssets().open(file), "UTF-8"))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        } catch (java.io.IOException e) {
            return S.t(this, "خواندن راهنما ممکن نشد.", "The help text could not be loaded.");
        }
    }

    private void showHelp() {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(S.t(this, "راهنما", "Help"))
                .setMessage(loadHelp())
                .setPositiveButton(S.t(this, "بستن", "Close"), null)
                .create();
        dialog.show();
        dialog.getWindow().getDecorView().setLayoutDirection(
                S.fa(this) ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
    }

    // ---------------------------------------------------------------- TTS

    private android.speech.tts.TextToSpeech tts;
    private boolean ttsReady;
    private TessBaseAPI tessApi;
    private boolean tessInitialized = false;

    private void initTts() {
        tts = new android.speech.tts.TextToSpeech(this, status ->
                ttsReady = status == android.speech.tts.TextToSpeech.SUCCESS);
        
        // Start Tesseract4Android initialization in background
        new Thread(() -> {
            try {
                initTesseract();
            } catch (Exception e) {
            }
        }).start();
    }

    private void initTesseract() {
        if (tessInitialized) {
            return;
        }
        try {
            String dataPath = getFilesDir().getAbsolutePath();
            File tessDataDir = new File(dataPath, "tessdata");
            if (!tessDataDir.exists()) {
                tessDataDir.mkdirs();
            }
            String[] requiredModels = {"fas.traineddata", "eng.traineddata"};
            for (String model : requiredModels) {
                File modelFile = new File(tessDataDir, model);
                if (!modelFile.exists() || modelFile.length() == 0) {
                    copyAssetFile("tessdata/" + model, modelFile);
                }
            }
            tessApi = new TessBaseAPI();
            boolean success = tessApi.init(dataPath, "fas+eng");
            if (success) {
                tessApi.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_COLUMN);
                tessApi.setVariable("preserve_interword_spaces", "1");
                tessInitialized = true;
            }
        } catch (Exception e) {
        }
    }

    private void copyAssetFile(String assetPath, File outFile) throws java.io.IOException {
        try (java.io.InputStream in = getAssets().open(assetPath);
             java.io.FileOutputStream out = new java.io.FileOutputStream(outFile)) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            out.flush();
        }
    }

    private void copyAssetDir(String assetDir, String targetDir) throws java.io.IOException {
        String[] files = getAssets().list(assetDir);
        if (files == null || files.length == 0) {
            return;
        }
        for (String file : files) {
            String assetPath = assetDir + "/" + file;
            String targetPath = targetDir + "/" + file;
            copyAssetFile(assetPath, new File(targetPath));
        }
    }

    private boolean speakTts(String text) {
        if (tts == null || !ttsReady) return false;
        boolean arabic = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x0600 && c <= 0x06FF) { arabic = true; break; }
        }
        Locale loc = arabic ? new Locale("fa") : (S.fa(this) ? new Locale("fa") : Locale.ENGLISH);
        int r = tts.setLanguage(loc);
        if (r == android.speech.tts.TextToSpeech.LANG_MISSING_DATA
                || r == android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED) {
            return false;
        }
        return tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "acc") 
                == android.speech.tts.TextToSpeech.SUCCESS;
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        if (tessApi != null) {
            tessApi.recycle();
            tessApi = null;
        }
        super.onDestroy();
    }

    // ---------------------------------------------------------------- read mode

    private String cursorInfo() {
        int p = cursor();
        String ch = p >= editor.length() ? S.t(this, "انتهای متن", "end of text") : charText(p);
        return S.t(this, "مکان نما: ", "Cursor position: ") + p
                + S.t(this, "، حرف: ", ", character: ") + ch;
    }

    private String selectedTextOrNone() {
        int s = selStart();
        int e = selEnd();
        if (s == e) return S.t(this, "متنی انتخاب نشده است", "Nothing is selected");
        return editor.getText().subSequence(s, e).toString();
    }

    private String lineText() {
        return lineTextAt(cursor());
    }

    private String prevLineText() {
        Layout lo = editor.getLayout();
        if (lo == null || lo.getLineCount() == 0) return S.t(this, "خطی موجود نیست", "No line available");
        int p = Math.min(cursor(), editor.length());
        int ln = lo.getLineForOffset(p);
        if (ln <= 0) return S.t(this, "ابتدای متن", "Start of text");
        int pos = lo.getLineStart(ln - 1);
        return lineTextAt(pos);
    }

    private String nextLineText() {
        Layout lo = editor.getLayout();
        if (lo == null || lo.getLineCount() == 0) return S.t(this, "خطی موجود نیست", "No line available");
        int p = Math.min(cursor(), editor.length());
        int ln = lo.getLineForOffset(p);
        if (ln >= lo.getLineCount() - 1) return S.t(this, "انتهای متن", "End of text");
        int pos = lo.getLineStart(ln + 1);
        return lineTextAt(pos);
    }

    private String lineTextAt(int p) {
        CharSequence t = editor.getText();
        p = Math.min(p, t.length());
        int st = p;
        while (st > 0 && t.charAt(st - 1) != '\n') st--;
        int en = p;
        while (en < t.length() && t.charAt(en) != '\n') en++;
        Layout lo = editor.getLayout();
        if (lo != null && t.length() > 0) {
            int ln = lo.getLineForOffset(Math.min(p, t.length()));
            st = Math.max(st, lo.getLineStart(ln));
            en = Math.min(en, Math.max(st, lo.getLineEnd(ln)));
        }
        String r = t.subSequence(st, en).toString().trim();
        return r.isEmpty() ? S.t(this, "خط خالی", "Empty line") : r;
    }

    private String paragraphText() {
        return paragraphTextAt(cursor());
    }

    private String prevParagraphText() {
        CharSequence t = editor.getText();
        int p = Math.min(cursor(), t.length());
        int st = p;
        while (st > 0 && t.charAt(st - 1) != '\n') st--;
        if (st == 0) return S.t(this, "ابتدای متن", "Start of text");
        st--;
        return paragraphTextAt(st);
    }

    private String nextParagraphText() {
        CharSequence t = editor.getText();
        int p = Math.min(cursor(), t.length());
        int en = p;
        while (en < t.length() && t.charAt(en) != '\n') en++;
        if (en >= t.length()) return S.t(this, "انتهای متن", "End of text");
        en++;
        return paragraphTextAt(en);
    }

    private String paragraphTextAt(int p) {
        CharSequence t = editor.getText();
        p = Math.min(p, t.length());
        int st = p;
        while (st > 0 && t.charAt(st - 1) != '\n') st--;
        int en = p;
        while (en < t.length() && t.charAt(en) != '\n') en++;
        String r = t.subSequence(st, en).toString().trim();
        return r.isEmpty() ? S.t(this, "پاراگراف خالی", "Empty paragraph") : r;
    }

    private String toEndText() {
        int p = Math.min(cursor(), editor.length());
        String r = editor.getText().subSequence(p, editor.length()).toString().trim();
        return r.isEmpty() ? endText() : r;
    }

    // Position helpers for line/paragraph navigation
    private int currLineStartPos() {
        Layout lo = editor.getLayout();
        if (lo == null || lo.getLineCount() == 0) return 0;
        int p = Math.min(cursor(), editor.length());
        int ln = lo.getLineForOffset(p);
        return lo.getLineStart(ln);
    }

    private int prevLineStartPos() {
        Layout lo = editor.getLayout();
        if (lo == null || lo.getLineCount() == 0) return 0;
        int p = Math.min(cursor(), editor.length());
        int ln = lo.getLineForOffset(p);
        if (ln <= 0) return 0;
        return lo.getLineStart(ln - 1);
    }

    private int nextLineStartPos() {
        Layout lo = editor.getLayout();
        if (lo == null || lo.getLineCount() == 0) return editor.length();
        int p = Math.min(cursor(), editor.length());
        int ln = lo.getLineForOffset(p);
        if (ln >= lo.getLineCount() - 1) return editor.length();
        return lo.getLineStart(ln + 1);
    }

    private int currParaStartPos() {
        CharSequence t = editor.getText();
        int p = Math.min(cursor(), t.length());
        int st = p;
        while (st > 0 && t.charAt(st - 1) != '\n') st--;
        return st;
    }

    private int prevParaStartPos() {
        CharSequence t = editor.getText();
        int p = Math.min(cursor(), t.length());
        int st = p;
        while (st > 0 && t.charAt(st - 1) != '\n') st--;
        if (st == 0) return 0;
        st--;
        while (st > 0 && t.charAt(st - 1) != '\n') st--;
        return st;
    }

    private int nextParaStartPos() {
        CharSequence t = editor.getText();
        int p = Math.min(cursor(), t.length());
        int en = p;
        while (en < t.length() && t.charAt(en) != '\n') en++;
        if (en >= t.length()) return t.length();
        en++;
        return en;
    }

    private void readAloud(String text) {
        announce(text);
    }

    private void showReadMode() {
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setLayoutDirection(S.fa(this) ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        int pad = (int) (8 * getResources().getDisplayMetrics().density);

        int p = Math.min(cursor(), editor.length());
        
        // labels - reordered per user request
        // 1. Cursor position (number only)
        TextView lbl1 = new TextView(this);
        lbl1.setText(S.t(this, "موضع مکان نما: ", "Cursor position: ") + cursor());
        lbl1.setTextSize(16);
        lbl1.setPadding(pad, pad, pad, pad);
        box.addView(lbl1);

        // 2. Current character
        TextView lbl2 = new TextView(this);
        lbl2.setText(S.t(this, "حرف فعلی: ", "Current character: ")
                + (p >= editor.length() ? endText() : charText(p)));
        lbl2.setTextSize(16);
        lbl2.setPadding(pad, pad, pad, pad);
        box.addView(lbl2);

        // 3. Previous character
        TextView lbl3 = new TextView(this);
        lbl3.setText(S.t(this, "حرف قبلی: ", "Previous character: ")
                + (p <= 0 ? startText() : charText(prevCharPos(p))));
        lbl3.setTextSize(16);
        lbl3.setPadding(pad, pad, pad, pad);
        box.addView(lbl3);

        // 4. Next character
        TextView lbl4 = new TextView(this);
        lbl4.setText(S.t(this, "حرف بعدی: ", "Next character: ")
                + (p >= editor.length() ? endText() : charText(nextCharPos(p))));
        lbl4.setTextSize(16);
        lbl4.setPadding(pad, pad, pad, pad);
        box.addView(lbl4);

        // 5. Previous word
        TextView lbl5 = new TextView(this);
        lbl5.setText(S.t(this, "کلمه قبلی: ", "Previous word: ")
                + (p <= 0 ? startText() : wordText(prevWordPos(p))));
        lbl5.setTextSize(16);
        lbl5.setPadding(pad, pad, pad, pad);
        box.addView(lbl5);

        // 6. Current word
        TextView lbl6 = new TextView(this);
        lbl6.setText(S.t(this, "کلمه فعلی: ", "Current word: ") + currentWordText(p));
        lbl6.setTextSize(16);
        lbl6.setPadding(pad, pad, pad, pad);
        box.addView(lbl6);

        // 7. Next word
        TextView lbl7 = new TextView(this);
        lbl7.setText(S.t(this, "کلمه بعدی: ", "Next word: ")
                + wordText(nextWordPos(p)));
        lbl7.setTextSize(16);
        lbl7.setPadding(pad, pad, pad, pad);
        box.addView(lbl7);

        // Line buttons row
        android.widget.LinearLayout lineRow = new android.widget.LinearLayout(this);
        lineRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        lineRow.setLayoutDirection(S.fa(this) ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        
        Button btnPrevLine = new Button(this);
        btnPrevLine.setText(S.t(this, "خط قبلی", "Previous line"));
        btnPrevLine.setAllCaps(false);
        btnPrevLine.setMinHeight((int) (52 * getResources().getDisplayMetrics().density));
        android.widget.LinearLayout.LayoutParams lp1 = new android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        btnPrevLine.setLayoutParams(lp1);
        btnPrevLine.setOnClickListener(v -> {
            moveTo(prevLineStartPos(), false, KIND_OTHER);
            updateLabel();
            readAloud(lineText());
        });
        lineRow.addView(btnPrevLine);
        
        Button btnCurrLine = new Button(this);
        btnCurrLine.setText(S.t(this, "خط فعلی", "Current line"));
        btnCurrLine.setAllCaps(false);
        btnCurrLine.setMinHeight((int) (52 * getResources().getDisplayMetrics().density));
        android.widget.LinearLayout.LayoutParams lp2 = new android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        btnCurrLine.setLayoutParams(lp2);
        btnCurrLine.setOnClickListener(v -> {
            moveTo(currLineStartPos(), false, KIND_OTHER);
            updateLabel();
            readAloud(lineText());
        });
        lineRow.addView(btnCurrLine);
        
        Button btnNextLine = new Button(this);
        btnNextLine.setText(S.t(this, "خط بعدی", "Next line"));
        btnNextLine.setAllCaps(false);
        btnNextLine.setMinHeight((int) (52 * getResources().getDisplayMetrics().density));
        android.widget.LinearLayout.LayoutParams lp3 = new android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        btnNextLine.setLayoutParams(lp3);
        btnNextLine.setOnClickListener(v -> {
            moveTo(nextLineStartPos(), false, KIND_OTHER);
            updateLabel();
            readAloud(lineText());
        });
        lineRow.addView(btnNextLine);
        
        box.addView(lineRow);

        // Paragraph buttons row
        android.widget.LinearLayout paraRow = new android.widget.LinearLayout(this);
        paraRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        paraRow.setLayoutDirection(S.fa(this) ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        
        Button btnPrevPara = new Button(this);
        btnPrevPara.setText(S.t(this, "پاراگراف قبلی", "Previous paragraph"));
        btnPrevPara.setAllCaps(false);
        btnPrevPara.setMinHeight((int) (52 * getResources().getDisplayMetrics().density));
        android.widget.LinearLayout.LayoutParams lp4 = new android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        btnPrevPara.setLayoutParams(lp4);
        btnPrevPara.setOnClickListener(v -> {
            moveTo(prevParaStartPos(), false, KIND_OTHER);
            updateLabel();
            readAloud(paragraphText());
        });
        paraRow.addView(btnPrevPara);
        
        Button btnCurrPara = new Button(this);
        btnCurrPara.setText(S.t(this, "پاراگراف فعلی", "Current paragraph"));
        btnCurrPara.setAllCaps(false);
        btnCurrPara.setMinHeight((int) (52 * getResources().getDisplayMetrics().density));
        android.widget.LinearLayout.LayoutParams lp5 = new android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        btnCurrPara.setLayoutParams(lp5);
        btnCurrPara.setOnClickListener(v -> {
            moveTo(currParaStartPos(), false, KIND_OTHER);
            updateLabel();
            readAloud(paragraphText());
        });
        paraRow.addView(btnCurrPara);
        
        Button btnNextPara = new Button(this);
        btnNextPara.setText(S.t(this, "پاراگراف بعدی", "Next paragraph"));
        btnNextPara.setAllCaps(false);
        btnNextPara.setMinHeight((int) (52 * getResources().getDisplayMetrics().density));
        android.widget.LinearLayout.LayoutParams lp6 = new android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        btnNextPara.setLayoutParams(lp6);
        btnNextPara.setOnClickListener(v -> {
            moveTo(nextParaStartPos(), false, KIND_OTHER);
            updateLabel();
            readAloud(paragraphText());
        });
        paraRow.addView(btnNextPara);
        
        box.addView(paraRow);

        Button btn3 = new Button(this);
        btn3.setText(S.t(this, "خواندن تا انتهای متن", "Read to end of text"));
        btn3.setAllCaps(false);
        btn3.setMinHeight((int) (52 * getResources().getDisplayMetrics().density));
        btn3.setOnClickListener(v -> readAloud(toEndText()));
        box.addView(btn3);

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this)
                .setTitle(S.t(this, "خواندن", "Read"))
                .setView(sv)
                .setPositiveButton(S.t(this, "بستن", "Close"), (d, w) -> {
                    
                })
                .show();
    }

    private void applyLanguage() {
        boolean fa = S.fa(this);
        root.setLayoutDirection(fa ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);

        String name = S.t(this, "ویرایشگر متن دسترس پذیر", "Accessible Text Editor");
        setTitle(name);
        titleView.setText(name);
        btnMenu.setText(S.t(this, "منو", "Menu"));
        btnReadMode.setText(S.t(this, "خواندن", "Read"));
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
        btnDelete.setText(S.t(this, "حذف بعدی", "Delete forward"));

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
        int pos = cursor();
        int len = editor.length();
        
        // Previous character
        if (pos > 0) {
            char prev = editor.getText().charAt(pos - 1);
            lblPrevChar.setText(S.t(this, "قبلی: ", "Prev: ") + charName(prev));
        } else {
            lblPrevChar.setText(S.t(this, "قبلی: -", "Prev: -"));
        }
        
        // Current character
        if (pos < len) {
            char curr = editor.getText().charAt(pos);
            lblCurrChar.setText(S.t(this, "فعلی: ", "Curr: ") + charName(curr));
        } else {
            lblCurrChar.setText(S.t(this, "فعلی: -", "Curr: -"));
        }
        
        // Next character
        if (pos < len - 1) {
            char next = editor.getText().charAt(pos + 1);
            lblNextChar.setText(S.t(this, "بعدی: ", "Next: ") + charName(next));
        } else {
            lblNextChar.setText(S.t(this, "بعدی: -", "Next: -"));
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleViewIntent(intent);
    }

    private void handleViewIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_VIEW.equals(action) && intent.getData() != null) {
            readFile(intent.getData());
        } else if (Intent.ACTION_SEND.equals(action)) {
            if (intent.hasExtra(Intent.EXTRA_STREAM)) {
                Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
                if (uri != null) readFile(uri);
            } else if (intent.hasExtra(Intent.EXTRA_TEXT)) {
                String text = intent.getStringExtra(Intent.EXTRA_TEXT);
                if (text != null) editor.setText(text);
            }
        }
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

    private String charName(char c) {
        if (c == ' ' || c == 0x00A0) {
            return S.t(this, "فاصله", "Space");
        }
        if (c == '\n') {
            return S.t(this, "خط جدید", "New line");
        }
        if (c == '\t') {
            return S.t(this, "تب", "Tab");
        }
        if (c == 0x200C) {
            return S.t(this, "نیم‌فاصله", "ZWNJ");
        }
        return String.valueOf(c);
    }

    private void deleteForward() {
        int start = editor.getSelectionStart();
        int end = editor.getSelectionEnd();
        int lo = Math.min(start, end);
        int hi = Math.max(start, end);
        Editable text = editor.getText();
        if (lo != hi) {
            text.delete(lo, hi);
            editor.setSelection(lo);
        } else if (hi < text.length()) {
            int next = hi + Character.charCount(Character.codePointAt(text, hi));
            text.delete(hi, next);
            editor.setSelection(hi);
        }
        updateLabel();
    }

    private void setAutoRepeat(Button button, Runnable action) {
        button.setOnClickListener(v -> action.run());
        button.setOnTouchListener(new View.OnTouchListener() {
            private boolean held;
            private boolean repeated;
            private final Runnable repeat = new Runnable() {
                @Override public void run() {
                    if (!held || !button.isEnabled()) return;
                    repeated = true;
                    action.run();
                    handler.postDelayed(this, 120);
                }
            };
            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        held = true;
                        repeated = false;
                        view.setPressed(true);
                        handler.removeCallbacks(repeat);
                        handler.postDelayed(repeat, 400);
                        return true;
                    case MotionEvent.ACTION_UP:
                        held = false;
                        handler.removeCallbacks(repeat);
                        view.setPressed(false);
                        if (!repeated) view.performClick();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        held = false;
                        handler.removeCallbacks(repeat);
                        view.setPressed(false);
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    private void updateButtons() {
        boolean has = editor.length() > 0;
        Button[] others = {btnCut, btnCopy, btnSelectAll, btnHome, btnUp, btnDown, btnEnd,
                btnDelete, btnSelToggle, btnPrevWord, btnPrevChar, btnNextChar, btnNextWord};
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

    /** The word containing the cursor position. */
    private String currentWordText(int pos) {
        CharSequence t = editor.getText();
        int n = t.length();
        if (pos >= n) {
            return endText();
        }
        
        // If cursor is on whitespace, find the next word
        if (isWs(t.charAt(pos))) {
            int i = pos;
            while (i < n && isWs(t.charAt(i))) {
                i++;
            }
            if (i >= n) {
                return endText();
            }
            pos = i;
        }
        
        // Find start of word
        int start = pos;
        while (start > 0 && !isWs(t.charAt(start - 1))) {
            start--;
        }
        
        // Find end of word
        int end = pos;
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
        moveTo(newPos, delta > 0, KIND_LINE);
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
            if (kind == KIND_LINE) {
                announce(lineTextAt(pos));
            } else if (kind == KIND_WORD) {
                announce(wordText(pos));
            } else {
                announce(charText(pos));
            }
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
        
        // Show confirmation dialog before cutting
        new AlertDialog.Builder(this)
                .setTitle(S.t(this, "تایید برش", "Confirm Cut"))
                .setMessage(S.t(this, "آیا می‌خواهید این متن را برش دهید؟\n" + text, "Do you want to cut this text?\n" + text))
                .setPositiveButton(S.t(this, "بله، برش بده", "Yes, Cut"), (d, w) -> {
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
                })
                .setNegativeButton(S.t(this, "انصراف", "Cancel"), (d, w) -> {
                    announce(S.t(this, "برش لغو شد", "Cut cancelled"));
                })
                .show();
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
