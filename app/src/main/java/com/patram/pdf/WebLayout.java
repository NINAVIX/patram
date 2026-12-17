package com.patram.pdf;

final class WebLayout {
    static int margin(String value) {
        int mm=Integer.parseInt(value.trim());
        if(mm<0 || mm>50) throw new IllegalArgumentException();
        return Math.round(mm*1000f/25.4f);
    }
}
