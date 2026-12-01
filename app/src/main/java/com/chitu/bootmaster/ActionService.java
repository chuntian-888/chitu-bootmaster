package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     boot 无障碍服务：只做返回键 / 最近任务 / 通知栏三个全局动作 BootService（步骤执行） 系统 performGlobalAction
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

/**
 * v1.9.45：一个极小的无障碍服务，只为「返回键 / 最近任务 / 通知栏」这三个全局动作。
 *
 * 普通应用没权限去按系统键，无障碍服务可以 performGlobalAction()。
 * 不做任何读取窗口内容的事（不监听文本、不抓界面），只保留一个可调用的静态入口。
 */
public class ActionService extends AccessibilityService {

    private static ActionService inst;

    public static final int G_BACK = 1;
    public static final int G_HOME = 2;
    public static final int G_RECENTS = 3;
    public static final int G_NOTIF = 4;

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        inst = this;
        Logger.i("无障碍服务已连接：返回键 / 最近任务 / 通知栏可用");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 不读任何界面内容
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        inst = null;
        super.onDestroy();
    }

    /** 服务是否已经开好（用户在设置里授权过） */
    public static boolean ready() {
        return inst != null;
    }

    /** 执行一个全局动作，返回是否成功 */
    public static boolean perform(int what) {
        ActionService s = inst;
        if (s == null) return false;
        int action;
        switch (what) {
            case G_BACK:
                action = AccessibilityService.GLOBAL_ACTION_BACK;
                break;
            case G_HOME:
                action = AccessibilityService.GLOBAL_ACTION_HOME;
                break;
            case G_RECENTS:
                action = AccessibilityService.GLOBAL_ACTION_RECENTS;
                break;
            case G_NOTIF:
                action = AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS;
                break;
            default:
                return false;
        }
        try {
            return s.performGlobalAction(action);
        } catch (Exception e) {
            Logger.e("全局动作失败: " + e);
            return false;
        }
    }
}
