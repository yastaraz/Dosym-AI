package ru.dosym.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.mediapipe.tasks.genai.llminference.LlmInference;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PICK_MODEL = 41;
    private static final String MODEL_FILE = "dosym-model.task";

    private LinearLayout messages;
    private ScrollView chatScroll;
    private EditText input;
    private TextView status;
    private Button sendButton;
    private LlmInference engine;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        addMessage("ДОСЫМ",
                "Привет! Выбери совместимый локальный `.task`-файл для начала общения.",
                false);

        File savedModel = new File(getFilesDir(), MODEL_FILE);
        if (savedModel.isFile() && savedModel.length() > 0) {
            loadModel(savedModel);
        }
    }

    private void buildUi() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(18), dp(18), dp(18), dp(12));
        page.setBackgroundColor(Color.rgb(246, 248, 251));

        TextView title = new TextView(this);
        title.setText("ДОСЫМ AI");
        title.setTextSize(25);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.rgb(24, 42, 66));
        page.addView(title);

        status = new TextView(this);
        status.setText("Модель не загружена · автономный режим");
        status.setTextSize(12);
        status.setTextColor(Color.DKGRAY);
        status.setPadding(0, dp(4), 0, dp(12));
        page.addView(status);

        Button choose = new Button(this);
        choose.setText("Выбрать локальную модель (.task)");
        choose.setOnClickListener(v -> chooseModel());
        page.addView(choose);

        chatScroll = new ScrollView(this);
        messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        messages.setPadding(0, dp(12), 0, dp(12));
        chatScroll.addView(messages);
        page.addView(chatScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        input = new EditText(this);
        input.setSingleLine(false);
        input.setMinLines(1);
        input.setMaxLines(4);
        input.setHint("Напиши сообщение...");
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));

        sendButton = new Button(this);
        sendButton.setText("Отправить");
        sendButton.setOnClickListener(v -> sendMessage());
        row.addView(sendButton);
        page.addView(row);
        setContentView(page);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void chooseModel() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"*/*", "application/octet-stream"});
        startActivityForResult(intent, PICK_MODEL);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_MODEL || resultCode != RESULT_OK
                || data == null || data.getData() == null) {
            return;
        }

        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {
        }

        status.setText("Копирую модель на устройство...");
        worker.execute(() -> copyAndLoadModel(uri));
    }

    private void copyAndLoadModel(Uri uri) {
        try {
            File model = new File(getFilesDir(), MODEL_FILE);
            File temporary = new File(getFilesDir(), MODEL_FILE + ".tmp");
            if (temporary.exists()) {
                //noinspection ResultOfMethodCallIgnored
                temporary.delete();
            }

            try (InputStream inputStream = getContentResolver().openInputStream(uri);
                 OutputStream outputStream = new FileOutputStream(temporary)) {
                if (inputStream == null) {
                    throw new IOException("Не удалось открыть файл модели");
                }
                byte[] buffer = new byte[1024 * 1024];
                int read;
                while ((read = inputStream.read(buffer)) > 0) {
                    outputStream.write(buffer, 0, read);
                }
            }

            if (!temporary.renameTo(model)) {
                throw new IOException("Не удалось сохранить модель");
            }
            loadModel(model);
        } catch (Exception exception) {
            runOnUiThread(() ->
                    status.setText("Не удалось загрузить модель: "
                            + exception.getMessage()));
        }
    }

    private void loadModel(File model) {
        worker.execute(() -> {
            runOnUiThread(() ->
                    status.setText("Загружаю модель… не закрывай приложение"));
            try {
                LlmInference.LlmInferenceOptions options =
                        LlmInference.LlmInferenceOptions.builder()
                                .setModelPath(model.getAbsolutePath())
                                .setMaxTokens(512)
                                .build();
                LlmInference loaded = LlmInference.createFromOptions(this, options);
                engine = loaded;
                runOnUiThread(() ->
                        status.setText("Модель загружена · ответы работают локально"));
            } catch (Exception exception) {
                runOnUiThread(() ->
                        status.setText("Не удалось загрузить модель: "
                                + exception.getMessage()));
            }
        });
    }

    private void sendMessage() {
        String prompt = input.getText().toString().trim();
        if (prompt.isEmpty()) {
            return;
        }

        input.setText("");
        addMessage("Ты", prompt, true);
        if (engine == null) {
            addMessage("ДОСЫМ",
                    "Сначала выбери совместимый локальный файл модели `.task`.",
                    false);
            return;
        }

        sendButton.setEnabled(false);
        addMessage("ДОСЫМ", "Думаю…", false);
        worker.execute(() -> {
            try {
                String answer = engine.generateResponse(
                        "Ты — ДОСЫМ AI, русскоязычный локальный помощник.\n"
                                + "Отвечай по-русски, если пользователь не попросил иной язык.\n"
                                + "Пользователь: " + prompt + "\nДОСЫМ:");
                runOnUiThread(() -> {
                    replaceLastAssistantMessage(answer);
                    sendButton.setEnabled(true);
                });
            } catch (Exception exception) {
                runOnUiThread(() -> {
                    replaceLastAssistantMessage("Ошибка: " + exception.getMessage());
                    sendButton.setEnabled(true);
                });
            }
        });
    }

    private void replaceLastAssistantMessage(String text) {
        int last = messages.getChildCount() - 1;
        if (last >= 0) {
            messages.removeViewAt(last);
        }
        addMessage("ДОСЫМ", text, false);
    }

    private void addMessage(String who, String body, boolean user) {
        TextView bubble = new TextView(this);
        bubble.setText(who + "\n" + body);
        bubble.setTextSize(15);
        bubble.setTextColor(Color.rgb(30, 40, 52));
        bubble.setPadding(dp(14), dp(10), dp(14), dp(10));
        bubble.setBackgroundColor(user
                ? Color.rgb(220, 235, 250)
                : Color.WHITE);

        LinearLayout.LayoutParams layoutParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        layoutParams.setMargins(0, dp(5), 0, dp(5));
        bubble.setLayoutParams(layoutParams);
        messages.addView(bubble);
        chatScroll.post(() -> chatScroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    @Override
    protected void onDestroy() {
        worker.shutdown();
        if (engine != null) {
            engine.close();
        }
        super.onDestroy();
    }
}
