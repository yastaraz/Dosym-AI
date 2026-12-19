package ru.dosym.ai;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.graphics.Typeface;
import android.graphics.Color;
import com.google.mediapipe.tasks.genai.llminference.LlmInference;
import java.io.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PICK_MODEL = 41;
    private LinearLayout messages;
    private EditText input;
    private TextView status;
    private LlmInference engine;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        buildUi();
        addMessage("ДОСЫМ", "Привет! Я ДОСЫМ AI. Выбери совместимую локальную модель .task, чтобы начать общение. После загрузки модели ответы будут генерироваться на устройстве.", false);
    }

    private void buildUi() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(18, 18, 18, 12);
        page.setBackgroundColor(Color.rgb(246,248,251));

        TextView title = new TextView(this);
        title.setText("ДОСЫМ AI");
        title.setTextSize(25);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.rgb(24,42,66));
        page.addView(title);

        status = new TextView(this);
        status.setText("Модель не загружена · автономный режим");
        status.setTextSize(12);
        status.setTextColor(Color.DKGRAY);
        status.setPadding(0,4,0,12);
        page.addView(status);

        Button choose = new Button(this);
        choose.setText("Выбрать локальную модель (.task)");
        choose.setOnClickListener(v -> chooseModel());
        page.addView(choose);

        ScrollView scroll = new ScrollView(this);
        messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        messages.setPadding(0,12,0,12);
        scroll.addView(messages);
        page.addView(scroll, new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        input = new EditText(this);
        input.setSingleLine(false);
        input.setMinLines(1);
        input.setMaxLines(4);
        input.setHint("Напиши сообщение...");
        row.addView(input, new LinearLayout.LayoutParams(0,-2,1));
        Button send = new Button(this);
        send.setText("Отправить");
        send.setOnClickListener(v -> sendMessage());
        row.addView(send);
        page.addView(row);
        setContentView(page);
    }

    private void chooseModel() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i, PICK_MODEL);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request,result,data);
        if (request != PICK_MODEL || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        status.setText("Копирую модель на устройство...");
        worker.execute(() -> {
            try {
                File model = new File(getFilesDir(), "dosym-model.task");
                try (InputStream in = getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(model)) {
                    byte[] b = new byte[1024*1024]; int n;
                    while ((n = in.read(b)) > 0) out.write(b,0,n);
                }
                runOnUiThread(() -> status.setText("Загружаю модель… не закрывай приложение"));
                LlmInference.LlmInferenceOptions options =
                    LlmInference.LlmInferenceOptions.builder()
                        .setModelPath(model.getAbsolutePath())
                        .setMaxTokens(512)
                        .build();
                LlmInference loaded = LlmInference.createFromOptions(this, options);
                engine = loaded;
                runOnUiThread(() -> status.setText("Модель загружена · ответы работают локально"));
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("Не удалось загрузить модель: " + e.getMessage()));
            }
        });
    }

    private void sendMessage() {
        String prompt = input.getText().toString().trim();
        if (prompt.isEmpty()) return;
        input.setText("");
        addMessage("Ты", prompt, true);
        if (engine == null) {
            addMessage("ДОСЫМ", "Сначала выбери совместимую модель .task. Без неё локальная генерация недоступна.", false);
            return;
        }
        addMessage("ДОСЫМ", "Думаю…", false);
        worker.execute(() -> {
            try {
                String answer = engine.generateResponse("Ты — ДОСЫМ AI, спокойный и полезный русскоязычный помощник. Отвечай по-русски, если пользователь не попросил иначе.\nПользователь: " + prompt + "\nДОСЫМ:");
                runOnUiThread(() -> {
                    int last = messages.getChildCount()-1;
                    if (last >= 0) messages.removeViewAt(last);
                    addMessage("ДОСЫМ", answer, false);
                });
            } catch (Exception e) {
                runOnUiThread(() -> addMessage("Ошибка", e.getMessage(), false));
            }
        });
    }

    private void addMessage(String who, String body, boolean user) {
        TextView bubble = new TextView(this);
        bubble.setText(who + "\n" + body);
        bubble.setTextSize(15);
        bubble.setTextColor(Color.rgb(30,40,52));
        bubble.setPadding(14,10,14,10);
        bubble.setBackgroundColor(user ? Color.rgb(220,235,250) : Color.WHITE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
        lp.setMargins(0,5,0,5);
        bubble.setLayoutParams(lp);
        messages.addView(bubble);
    }

    @Override protected void onDestroy() {
        worker.shutdown();
        if (engine != null) engine.close();
        super.onDestroy();
    }
}
