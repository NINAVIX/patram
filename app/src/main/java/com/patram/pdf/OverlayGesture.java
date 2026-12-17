package com.patram.pdf;

/** Shared gesture state for centered text and top-left anchored signatures. */
final class OverlayGesture {
    private final float[] state;
    private final boolean signature;
    private float x, y, angle, bearing, initialWidth, initialHeight, span, baseWidth, baseHeight;
    private boolean twisted, tracking;

    OverlayGesture(float[] state, boolean signature) {
        this.state = state;
        this.signature = signature;
    }

    void begin() {
        x = state[0];
        y = state[1];
        angle = state[4];
        initialWidth=state[2];
        initialHeight=state[3];
        twisted = tracking = false;
    }

    static float snap(float value) {
        float guide=Math.round(value*4)/4f;
        return Math.abs(guide-value)<=.015f ? guide : value;
    }

    static int snapAngle(float degrees) {
        int nearest=Math.round(degrees/45)*45;
        return Math.abs(degrees-nearest)<=3 ? nearest : Math.round(degrees);
    }

    void move(float px, float py) {
        px=snap(px);
        py=snap(py);
        if (twisted) return;
        state[0] = Math.max(0, Math.min(1, px)) - (signature ? state[2]/2 : 0);
        state[1] = Math.max(0, Math.min(1, py)) - (signature ? state[3]/2 : 0);
    }

    void pair() {
        // The first finger may have moved before the second landed.
        if (!twisted) {
            state[0] = x;
            state[1] = y;
        }
        twisted = true;
        tracking = false;
    }

    void twist(float dx, float dy, float minSpan) {
        if (Math.hypot(dx,dy) < minSpan) {
            tracking = false;
            return;
        }
        float distance=(float)Math.hypot(dx,dy);
        if (!tracking) {
            span=distance;
            baseWidth=state[2]; baseHeight=state[3];
        } else if (signature) {
            float factor=Math.max(.04f,Math.min(1f,Math.max(baseWidth,baseHeight)*distance/span))
                    / Math.max(baseWidth,baseHeight);
            state[2]=baseWidth*factor;
            state[3]=baseHeight*factor;
            state[0]=x+(initialWidth-state[2])/2;
            state[1]=y+(initialHeight-state[3])/2;
        } else if (baseWidth>=6) {
            state[2]=Math.round(Math.max(6,Math.min(120,baseWidth*distance/span)));
        }
        float next = (float)Math.toDegrees(Math.atan2(dy,dx));
        if (tracking) {
            angle = (angle + next - bearing) % 360;
            if (angle > 180) angle -= 360;
            if (angle < -180) angle += 360;
            state[4] = snapAngle(angle);
        }
        bearing = next;
        tracking = true;
    }

    void cancel(float originalAngle) {
        state[0] = x;
        state[1] = y;
        state[2]=initialWidth; state[3]=initialHeight;
        state[4] = originalAngle;
    }
}
