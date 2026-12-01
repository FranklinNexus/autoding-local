package org.autoding.research;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Iterator;
import org.json.JSONException;
import org.json.JSONObject;

/** A date is stored only when it differs from the weekly rule. Edits stay private until Save. */
final class WorkCalendarDialog {
    interface Save { boolean apply(JSONObject overrides); }
    private static final int INK=0xff172b35, MUTED=0xff52646a, GREEN=0xff075e52, WORK=0xffdbefe8, LIGHT=0xfff3f4f4;
    private static final String[] DAYS={"一","二","三","四","五","六","日"};
    private final Activity activity;
    private final int mask;
    private final JSONObject draft=new JSONObject();
    private final LocalDate today=LocalDate.now(NativeRunPolicy.ZONE);
    private final YearMonth firstMonth=YearMonth.from(today),lastMonth=firstMonth.plusMonths(12);
    private YearMonth month=firstMonth;
    private LinearLayout grid;
    private TextView monthName,selection;
    private Button previous,next;

    static boolean isWorkday(LocalDate date,int mask,JSONObject overrides){
        String key=date.toString();
        return overrides!=null&&overrides.has(key)?overrides.optBoolean(key):weekly(date,mask);
    }
    private static boolean weekly(LocalDate date,int mask){return (mask&(1<<(date.getDayOfWeek().getValue()-1)))!=0;}
    private WorkCalendarDialog(Activity activity,int mask,JSONObject overrides){
        this.activity=activity;this.mask=mask;
        if(overrides!=null)for(Iterator<String> keys=overrides.keys();keys.hasNext();){
            String key=keys.next();Object value=overrides.opt(key);
            if(value instanceof Boolean&&key.compareTo(today.toString())>=0)put(key,(Boolean)value);
        }
    }
    static void show(Activity activity,int mask,String weekdays,JSONObject overrides,boolean enabled,Save save){
        new WorkCalendarDialog(activity,mask,overrides).display(weekdays,enabled,save);
    }
    private void display(String weekdays,boolean enabled,Save save){
        LinearLayout content=layout(true);content.setPadding(dp(14),dp(7),dp(14),dp(6));
        TextView rule=text("常规班表："+weekdays,15,MUTED,false);
        rule.setPadding(dp(4),dp(3),dp(4),dp(4));content.addView(rule);
        LinearLayout nav=layout(false);content.addView(nav);
        previous=arrow("‹","上个月",()->move(-1));next=arrow("›","下个月",()->move(1));
        nav.addView(previous,new LinearLayout.LayoutParams(dp(48),dp(48)));
        monthName=text("",20,INK,true);monthName.setGravity(Gravity.CENTER);nav.addView(monthName,new LinearLayout.LayoutParams(0,-2,1));
        nav.addView(next,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout week=layout(false);content.addView(week);
        for(String name:DAYS){TextView day=text(name,14,MUTED,false);day.setGravity(Gravity.CENTER);day.setMinHeight(dp(32));week.addView(day,new LinearLayout.LayoutParams(0,-2,1));}
        grid=layout(true);content.addView(grid);
        selection=text("",15,MUTED,false);selection.setPadding(dp(4),dp(10),dp(4),dp(3));content.addView(selection);
        ScrollView scroller=new ScrollView(activity);scroller.addView(content);
        render();
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("排班日历").setView(scroller)
            .setNegativeButton("取消",null).setPositiveButton(enabled?"保存":"保存并开启",null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(save.apply(draft))dialog.dismiss();
        }));
        dialog.show();
    }
    private void move(int delta){
        YearMonth target=month.plusMonths(delta);
        if(target.isBefore(firstMonth)||target.isAfter(lastMonth))return;
        month=target;render();monthName.announceForAccessibility(monthName.getText());
    }
    private void render(){
        monthName.setText(month.getYear()+" 年 "+month.getMonthValue()+" 月");
        previous.setEnabled(month.isAfter(firstMonth));previous.setAlpha(previous.isEnabled()?1f:.32f);
        next.setEnabled(month.isBefore(lastMonth));next.setAlpha(next.isEnabled()?1f:.32f);
        grid.removeAllViews();
        LocalDate first=month.atDay(1);
        int offset=first.getDayOfWeek().getValue()-1,days=month.lengthOfMonth();
        for(int i=0;i<(offset+days+6)/7;i++){
            LinearLayout row=layout(false);grid.addView(row);
            for(int j=0;j<7;j++){
                int number=i*7+j-offset+1;
                LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,-1,1);
                cell.setMargins(dp(1),dp(2),dp(1),dp(2));
                if(number<1||number>days){row.addView(new View(activity),cell);continue;}
                LocalDate date=month.atDay(number);
                LinearLayout item=layout(true);item.setGravity(Gravity.CENTER);item.setMinimumHeight(dp(52));item.setPadding(0,dp(3),0,dp(3));
                TextView numberView=text(String.valueOf(number),18,INK,date.equals(today));item.addView(numberView);
                TextView marker=text("",13,MUTED,false);item.addView(marker);
                numberView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);marker.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                paint(item,numberView,marker,date);
                if(!date.isBefore(today))item.setOnClickListener(v->{
                    if(date.isBefore(LocalDate.now(NativeRunPolicy.ZONE))){render();return;}
                    boolean on=!isWorkday(date,mask,draft);
                    if(on==weekly(date,mask))draft.remove(date.toString());else put(date.toString(),on);
                    paint(item,numberView,marker,date);updateSummary();
                    item.announceForAccessibility(item.getContentDescription());
                });
                row.addView(item,cell);
            }
        }
        updateSummary();
    }
    private void paint(LinearLayout item,TextView number,TextView marker,LocalDate date){
        boolean past=date.isBefore(today),now=date.equals(today),on=isWorkday(date,mask,draft);
        number.setTextColor(past?MUTED:on?GREEN:INK);marker.setTextColor(on?GREEN:MUTED);
        marker.setText(past?"":on?"班":"休");
        GradientDrawable bg=new GradientDrawable();bg.setCornerRadius(dp(7));
        bg.setColor(past?Color.TRANSPARENT:on?WORK:LIGHT);
        if(now)bg.setStroke(dp(2),INK);
        item.setBackground(past?bg:new RippleDrawable(ColorStateList.valueOf(0x33172b35),bg,null));
        item.setSelected(!past&&on);item.setEnabled(!past);item.setFocusable(!past);
        item.setContentDescription(date+"，周"+DAYS[date.getDayOfWeek().getValue()-1]+(past?"，已过去":(now?"，今天":"")+(on?"，自动打卡":"，休息")));
    }
    private void updateSummary(){
        int working=0;
        for(int day=1;day<=month.lengthOfMonth();day++){
            LocalDate date=month.atDay(day);
            if(date.isBefore(today))continue;
            if(isWorkday(date,mask,draft))working++;
        }
        selection.setText((month.equals(firstMonth)?"本月剩余打卡日：":"本月打卡日：")+working+" 天");
    }
    private void put(String key,boolean value){try{draft.put(key,value);}catch(JSONException error){throw new IllegalStateException(error);}}
    private Button arrow(String label,String description,Runnable action){
        Button view=new Button(activity,null,android.R.attr.borderlessButtonStyle);
        view.setText(label);view.setTextSize(25);view.setTextColor(GREEN);view.setPadding(0,0,0,0);view.setMinWidth(0);view.setMinHeight(0);
        view.setContentDescription(description);view.setOnClickListener(v->action.run());return view;
    }
    private int dp(int size){return Math.round(size*activity.getResources().getDisplayMetrics().density);}
    private TextView text(String value,int size,int color,boolean bold){
        TextView v=new TextView(activity);v.setText(value);v.setTextSize(size);v.setTextColor(color);v.setIncludeFontPadding(false);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;
    }
    private LinearLayout layout(boolean vertical){LinearLayout v=new LinearLayout(activity);v.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);if(!vertical)v.setGravity(Gravity.CENTER_VERTICAL);return v;}
}
