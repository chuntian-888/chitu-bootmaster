package com.chitu.bootmaster;

import android.app.Application;
import android.content.Context;

public class App extends Application {

    private static Context appContext;

    @Override
    public void onCreate() {
        super.onCreate();
        appContext = this;
        Logger.init(this);
        Logger.i("应用启动");
    }

    public static Context ctx() {
        return appContext;
    }
}
