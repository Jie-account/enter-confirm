package local.enterconfirm.test;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

public class ProbeActivity extends Activity {
    private static final String CHANNEL = "entry_check";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        content.setPadding(padding, padding, padding, padding);
        content.setFocusableInTouchMode(true);
        setContentView(content);

        TextView title = new TextView(this);
        title.setText(pageTitle());
        title.setTextSize(25);
        content.addView(title);
        EditText editor = new EditText(this);
        editor.setHint("同一应用内的输入框");
        content.addView(editor);
        Button next = new Button(this);
        next.setText("打开测试内页");
        next.setOnClickListener(view -> new android.app.AlertDialog.Builder(this)
                .setMessage("同一应用内页").setPositiveButton("关闭", null).show());
        content.addView(next);
        Button notify = new Button(this);
        notify.setText("发送测试通知");
        notify.setOnClickListener(view -> sendNotification());
        content.addView(notify);
        content.requestFocus();
    }

    private void sendNotification() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
            return;
        }
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "确认流程测试",
                NotificationManager.IMPORTANCE_DEFAULT));
        Intent entry = new Intent(this, NotificationActivity.class);
        PendingIntent action = PendingIntent.getActivity(this, 1, entry,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        manager.notify(1, new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_info_details)
                .setContentTitle("确认流程入口测试")
                .setContentText("点此打开通知专用测试页")
                .setContentIntent(action).setAutoCancel(true).build());
    }

    String pageTitle() {
        return "测试应用首页";
    }
}
