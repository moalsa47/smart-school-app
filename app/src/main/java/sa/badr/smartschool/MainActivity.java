package sa.badr.smartschool;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.ViewGroup;
import android.webkit.*;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import org.json.JSONObject;
import org.json.JSONTokener;

/* نسخة مستقلة: الصفحة مضمّنة في التطبيق والبيانات محفوظة على الجهاز */
public class MainActivity extends Activity {
    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private static final int FILE_REQ = 7;
    private static final int RESTORE_REQ = 8;

    public class SaveBridge {
        @JavascriptInterface
        public boolean save(String name, String data) {
            try {
                String safe = name.replaceAll("[\\\\/:*?\"<>|]", "-");
                // علامة BOM لملفات CSV فقط حتى يقرأ Excel العربية بشكل صحيح
                byte[] bytes = (safe.endsWith(".csv") ? "\uFEFF" + data : data).getBytes(StandardCharsets.UTF_8);
                String where;
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Downloads.DISPLAY_NAME, safe);
                    v.put(MediaStore.Downloads.MIME_TYPE, safe.endsWith(".csv") ? "text/csv" : safe.endsWith(".json") ? "application/json" : "application/octet-stream");
                    Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (u == null) return false;
                    try (OutputStream os = getContentResolver().openOutputStream(u)) { os.write(bytes); }
                    where = "حُفظ الملف في التنزيلات: " + safe;
                } else {
                    File f = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), safe);
                    try (FileOutputStream os = new FileOutputStream(f)) { os.write(bytes); }
                    where = "حُفظ الملف في: " + f.getAbsolutePath();
                }
                final String msg = where;
                runOnUiThread(() -> Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show());
                return true;
            } catch (Exception e) { return false; }
        }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        web = new WebView(this);
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        web.addJavascriptInterface(new SaveBridge(), "AndroidSave");

        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("file".equals(u.getScheme())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) { }
                return true; // واتساب والاتصال والروابط الخارجية تفتح في تطبيقاتها
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try { startActivityForResult(p.createIntent(), FILE_REQ); } catch (Exception e) { fileCb = null; return false; }
                return true;
            }
        });

        if (b != null) web.restoreState(b); else web.loadUrl(getString(R.string.start_url));
    }

    @Override protected void onActivityResult(int rq, int rs, Intent d) {
        if (rq == FILE_REQ && fileCb != null) {
            fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(rs, d));
            fileCb = null;
        } else if (rq == RESTORE_REQ) {
            if (rs == RESULT_OK && d != null && d.getData() != null) restoreFrom(d.getData());
        } else super.onActivityResult(rq, rs, d);
    }

    /* ===== النسخ الاحتياطي: كل بيانات المدرسة محفوظة داخل التطبيق فقط ===== */
    private void showMenu() {
        String[] items = {"💾 حفظ نسخة احتياطية", "📥 استعادة نسخة احتياطية", "🚪 خروج من التطبيق"};
        new AlertDialog.Builder(this)
            .setTitle(R.string.app_name)
            .setItems(items, (dlg, i) -> {
                if (i == 0) backup();
                else if (i == 1) confirmRestore();
                else finish();
            })
            .setNegativeButton("إلغاء", null)
            .show();
    }

    private void backup() {
        web.evaluateJavascript("window.__ssExport ? window.__ssExport() : null", res -> {
            try {
                Object v = new JSONTokener(res).nextValue();
                if (!(v instanceof String)) { toast("تعذّر تجهيز النسخة الاحتياطية"); return; }
                String day = new SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(new Date());
                if (!new SaveBridge().save("نسخة-المنظومة-" + day + ".json", (String) v)) toast("تعذّر حفظ النسخة الاحتياطية");
            } catch (Exception e) { toast("تعذّر تجهيز النسخة الاحتياطية"); }
        });
    }

    private void confirmRestore() {
        new AlertDialog.Builder(this)
            .setTitle("استعادة نسخة احتياطية")
            .setMessage("ستُستبدل كل البيانات الحالية في التطبيق ببيانات الملف المختار. هل تريد المتابعة؟")
            .setPositiveButton("اختيار الملف", (dlg, i) -> {
                Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                it.addCategory(Intent.CATEGORY_OPENABLE);
                it.setType("*/*");
                try { startActivityForResult(it, RESTORE_REQ); } catch (Exception e) { toast("لا يوجد تطبيق لاختيار الملفات"); }
            })
            .setNegativeButton("إلغاء", null)
            .show();
    }

    private void restoreFrom(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) { toast("تعذّر قراءة الملف"); return; }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            String txt = new String(out.toByteArray(), StandardCharsets.UTF_8);
            if (txt.startsWith("\uFEFF")) txt = txt.substring(1);
            web.evaluateJavascript("window.__ssImport ? window.__ssImport(" + JSONObject.quote(txt) + ") : false", res -> {
                if ("false".equals(res)) toast("الملف غير صالح");
            });
        } catch (Exception e) { toast("تعذّر قراءة الملف"); }
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); web.saveState(o); }
    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else showMenu(); }
}
