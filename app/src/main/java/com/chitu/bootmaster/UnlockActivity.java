package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     boot 开机时闪一下的透明页，用于解除无密码锁屏 BootService · BootReceiver KeyguardManager
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.app.Activity;
import android.app.KeyguardManager;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;

/**
 * 透明的解锁辅助页：只在开机时闪一下，用来申请解除无密码锁屏。
 * 车机大多没有锁屏，这一页绝大多数情况下什么都不会显示。
 */
public class UnlockActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        try {
            KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            if (km != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                    @Override
                    public void onDismissSucceeded() {
                        Logger.i("锁屏已解除");
                        finish();
                    }

                    @Override
                    public void onDismissError() {
                        Logger.w("解除锁屏失败（可能有密码锁屏）");
                        finish();
                    }

                    @Override
                    public void onDismissCancelled() {
                        finish();
                    }
                });
            }
        } catch (Exception e) {
            Logger.e("解锁页异常: " + e);
            finish();
        }
        // 兜底，避免残留
        getWindow().getDecorView().postDelayed(new Runnable() {
            @Override
            public void run() {
                finish();
            }
        }, 2500);
    }
}
