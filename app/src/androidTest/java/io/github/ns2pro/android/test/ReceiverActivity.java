package io.github.ns2pro.android.test;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Standalone test APK activity. No dependency on the controller app, BLE, DSU or Shizuku. */
public final class ReceiverActivity extends Activity {
    private TextView status,buttons,axes;
    private int down,up,left,right;
    private long lastUpdate;
    private String last = "等待按键";
    private static final int INK = 0xff292929, GREEN = 0xff007044;

    private TextView row(LinearLayout host, String label, int size, int color) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER);
        int pad = (int)(getResources().getDisplayMetrics().density * 9);
        view.setPadding(pad,pad,pad,pad);
        host.addView(view);
        return view;
    }
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout host = new LinearLayout(this);
        host.setOrientation(LinearLayout.VERTICAL);
        host.setGravity(Gravity.CENTER);
        host.setBackgroundColor(0xfffafafa);
        row(host,"NS2ProCon   /   独立测试应用",15,0xffe60012);
        status = row(host,"请按下并松开 A，再拨动左右摇杆",24,INK);
        buttons = row(host,"",17,INK);
        axes = row(host,"",17,INK);
        row(host,"此页仅接收 Android 分发的手柄事件，不连接蓝牙。",14,0xff707070);
        refresh();
        setContentView(host);
    }
    private static boolean isPad(InputDevice device) {
        return device!=null && device.getVendorId()==0x1209 && device.getProductId()==0x4e32
                && "NS2ProCon Virtual Pad".equals(device.getName());
    }
    private void refresh() {
        buttons.setText("按下 " + down + " 次    松开 " + up + " 次    最近按键  " + last);
        axes.setText("最大偏转    左摇杆 " + left + "%    右摇杆 " + right + "%");
        if (down>0 && up>0 && left>20 && right>20) {
            status.setText("跨应用输入验证通过");
            status.setTextColor(GREEN);
        }
        lastUpdate = SystemClock.uptimeMillis();
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (!isPad(e.getDevice())) return super.dispatchKeyEvent(e);
        if (e.getAction()==KeyEvent.ACTION_DOWN && e.getRepeatCount()==0) down++;
        if (e.getAction()==KeyEvent.ACTION_UP) up++;
        last = KeyEvent.keyCodeToString(e.getKeyCode()).replace("KEYCODE_BUTTON_","");
        refresh();
        return true;
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (!e.isFromSource(InputDevice.SOURCE_JOYSTICK) || !isPad(e.getDevice()))
            return super.dispatchGenericMotionEvent(e);
        int a = distance(e,MotionEvent.AXIS_X,MotionEvent.AXIS_Y);
        int b = distance(e,MotionEvent.AXIS_Z,MotionEvent.AXIS_RZ);
        if (a>left || b>right || SystemClock.uptimeMillis()-lastUpdate>200) {
            left = Math.max(left,a);
            right = Math.max(right,b);
            refresh();
        }
        return true;
    }
    private int distance(MotionEvent event,int x,int y) {
        return Math.min(100,(int)Math.round(100*Math.hypot(event.getAxisValue(x),event.getAxisValue(y))));
    }
}
