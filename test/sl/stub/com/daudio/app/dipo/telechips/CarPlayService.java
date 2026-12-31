package com.daudio.app.dipo.telechips;

public class CarPlayService {
    public static final java.util.List<String> CALLS = new java.util.ArrayList<String>();
    public static boolean failTake, failUntake;
    public void changeModeTakeScreen(CarPlayTransferPriority p, CarPlayConstraint take, CarPlayConstraint borrow) {
        if (failTake) throw new RuntimeException("take");
        CALLS.add("take " + p + " " + take + " " + borrow);
    }
    public void changeModeUntakeScreen() {
        if (failUntake) throw new RuntimeException("untake");
        CALLS.add("untake");
    }
    public void requestUI(String url) { CALLS.add("requestUI[" + url + "]"); }
}
