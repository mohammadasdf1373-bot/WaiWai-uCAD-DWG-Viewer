package com.waiwai.cad;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class MainActivity extends Activity {
    private static final int PICK_DWG = 41;
    private TextView status;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 32, 24, 24);
        root.setBackgroundColor(0xfff3f5f8);

        TextView title = new TextView(this);
        title.setText("WaiWai CAD");
        title.setTextSize(26);
        title.setTextColor(0xff142b45);
        title.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(title, new LinearLayout.LayoutParams(-1, 72));

        Button open = new Button(this);
        open.setText("باز کردن فایل DWG");
        root.addView(open, new LinearLayout.LayoutParams(-1, 60));
        open.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/acad", "application/octet-stream"});
            startActivityForResult(i, PICK_DWG);
        });

        status = new TextView(this);
        status.setTextSize(16);
        status.setTextColor(0xff34495e);
        status.setPadding(0, 24, 0, 0);
        status.setText("در انتظار انتخاب فایل");
        root.addView(status, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_DWG || resultCode != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        status.setText("فایل انتخاب شد: " + uri.getLastPathSegment()
            + "\nموتور uCAD هنوز به بستهٔ ساخت متصل نشده است؛ نمایش DWG تا اتصال کتابخانه فعال نمی‌شود.");
    }
}
