package com.patram.pdf;

import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;

final class CoffeeCard {
    static void add(LinearLayout parent) {
        Context c=parent.getContext();
        float density=c.getResources().getDisplayMetrics().density;
        int u=Math.round(4*density);
        var bar=new LinearLayout(c);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(4*u,3*u,4*u,3*u);
        var fill=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xfffff48d,0xffffdc35,0xffffaf51});
        fill.setCornerRadius(7*u);
        bar.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x33995100),fill,null));
        var badge=new ImageView(c);
        badge.setImageResource(R.drawable.coffee_cup);
        bar.addView(badge,new LinearLayout.LayoutParams(12*u,12*u));
        var label=new TextView(c);
        label.setText(R.string.coffee_label);
        label.setTextSize(18);
        label.setTextColor(0xff231829);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setPadding(3*u,0,u,0);
        bar.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        var arrow=new TextView(c);
        arrow.setText("↗");
        arrow.setTextSize(23);
        arrow.setTextColor(0xff231829);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bar.addView(arrow);
        bar.setFocusable(true);
        bar.setContentDescription(c.getString(R.string.coffee_hint));
        bar.setOnClickListener(view->{
            try {c.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(c.getString(R.string.coffee_url))));}
            catch(ActivityNotFoundException e){ Toast.makeText(c,R.string.coffee_url,Toast.LENGTH_LONG).show(); }
        });
        var params=new LinearLayout.LayoutParams(-1,-2);
        params.setMargins(0,4*u,0,3*u);
        parent.addView(bar,params);
    }
}
