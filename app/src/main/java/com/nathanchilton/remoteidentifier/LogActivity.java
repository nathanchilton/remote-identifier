package com.nathanchilton.remoteidentifier;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Lists when the app identified, most recent first.
 */
public class LogActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_log);
        ListView list = findViewById(R.id.logList);
        TextView empty = findViewById(R.id.logEmpty);
        list.setEmptyView(empty);

        List<String> lines = new ArrayList<>();
        try {
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.getDefault());
            for (IdentificationLog.Entry entry : new IdentificationLog(getFilesDir()).read()) {
                String result = getString(entry.successful ? R.string.log_identified : R.string.log_failed);
                String detail = entry.detail.isEmpty() ? "" : "\n" + entry.detail;
                lines.add(0, format.format(new Date(entry.time)) + "  " + result + detail);
            }
        } catch (IOException e) {
            empty.setText(getString(R.string.log_unreadable, e.getMessage()));
        }
        list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, lines));
    }
}
