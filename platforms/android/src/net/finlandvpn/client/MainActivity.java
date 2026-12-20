package net.finlandvpn.client;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.net.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class MainActivity extends Activity {
    private TextView status,detail,profileLabel,routing,timer;
    private Button connect,importButton;
    private Theme.PowerSurface power;
    private ProfileStore store;
    private Settings settings;
    private boolean stored,importing,checking;
    private String profileSummary="Не добавлен",probeResult="Доступ в интернет ещё не проверен.";
    private long probeSession=-1,probeNetwork=-1;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final AtomicBoolean cancelled=new AtomicBoolean();
    private final Runnable refresh=new Runnable(){public void run(){render();ui.postDelayed(this,1000);}};
    private int dp(float n){return Theme.dp(this,n);}

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);store=new ProfileStore(this);settings=new Settings(this);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setStatusBarColor(Theme.BG);getWindow().setNavigationBarColor(Theme.BG);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(Theme.BG);
        LinearLayout root=column();root.setPadding(dp(18),dp(26),dp(18),dp(20));root.setBackground(new Theme.Background(this));scroll.addView(root);setContentView(scroll);
        if(Build.VERSION.SDK_INT>=30){getWindow().setDecorFitsSystemWindows(false);root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(dp(18)+safe.left,dp(20)+safe.top,dp(18)+safe.right,dp(20)+safe.bottom);return insets;
        });root.requestApplyInsets();}
        LinearLayout header=row();header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo=new ImageView(this);logo.setImageDrawable(new Theme.Logo());logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(logo,new LinearLayout.LayoutParams(dp(68),dp(68)));
        LinearLayout titles=column();titles.setPadding(dp(16),0,0,0);TextView brand=label("NVVPN",30,Theme.TEXT);brand.setTypeface(null,Typeface.BOLD);
        titles.addView(brand);titles.addView(label("Семейный VPN",16,Theme.MUTED));header.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton gear=new ImageButton(this);gear.setImageDrawable(Theme.icon(this,"settings",30));gear.setBackground(Theme.card(this,false));gear.setContentDescription("Настройки");
        gear.setPadding(dp(8),dp(8),dp(8),dp(8));gear.setScaleType(ImageView.ScaleType.FIT_CENTER);
        gear.setOnClickListener(v->settingsPage());header.addView(gear,new LinearLayout.LayoutParams(dp(48),dp(48)));root.addView(header);
        View sky=new View(this);int space=Math.max(100,Math.min(220,(int)(getResources().getDisplayMetrics().heightPixels/getResources().getDisplayMetrics().density*.22f)));
        root.addView(sky,new LinearLayout.LayoutParams(1,dp(space)));
        status=label("Не подключён",26,Theme.TEXT);status.setTypeface(null,Typeface.BOLD);status.setGravity(Gravity.CENTER);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);root.addView(status);
        detail=label("Нажмите, чтобы подключиться",14,Theme.MUTED);detail.setGravity(Gravity.CENTER);detail.setPadding(0,dp(10),0,dp(12));root.addView(detail);
        connect=button("Подключиться");connect.setTextSize(25);connect.setTypeface(null,Typeface.BOLD);connect.setMinHeight(dp(100));connect.setPadding(dp(24),dp(24),dp(24),dp(24));
        connect.setCompoundDrawables(Theme.icon(this,"power",34),null,null,null);connect.setCompoundDrawablePadding(dp(10));power=new Theme.PowerSurface();
        connect.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x334fffff),power,null));connect.setOnClickListener(v->toggle());root.addView(connect);
        LinearLayout cards=row();cards.setPadding(dp(10),dp(8),dp(10),dp(8));cards.setBackground(Theme.card(this,false));
        boolean stack=getResources().getConfiguration().fontScale>1.3f||getResources().getConfiguration().screenWidthDp<360;
        if(stack)cards.setOrientation(LinearLayout.VERTICAL);
        profileLabel=label("Профиль\nНе добавлен",14,Theme.TEXT);profileLabel.setCompoundDrawables(Theme.icon(this,"profile",25),null,null,null);profileLabel.setCompoundDrawablePadding(dp(10));
        profileLabel.setPadding(dp(8),dp(12),dp(8),dp(12));profileLabel.setMinHeight(dp(64));profileLabel.setBackground(Theme.card(this,false));profileLabel.setOnClickListener(v->profilePage());profileLabel.setFocusable(true);
        routing=label("Маршрутизация\nВесь трафик через VPN",13,Theme.TEXT);routing.setCompoundDrawables(Theme.icon(this,"routing",24),null,null,null);routing.setCompoundDrawablePadding(dp(10));
        routing.setPadding(dp(8),dp(12),dp(8),dp(12));routing.setMinHeight(dp(64));routing.setBackground(Theme.card(this,false));routing.setOnClickListener(v->exclusions());routing.setFocusable(true);
        cards.addView(profileLabel,new LinearLayout.LayoutParams(stack?-1:0,-2,stack?0:1));cards.addView(routing,new LinearLayout.LayoutParams(stack?-1:0,-2,stack?0:1));
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(22);root.addView(cards,cp);
        timer=label("◷  Время сессии: 00:00:00",16,Theme.MUTED);timer.setGravity(Gravity.CENTER);timer.setPadding(0,dp(18),0,dp(22));root.addView(timer);
        View rule=new View(this);rule.setBackgroundColor(0xff164554);root.addView(rule,new LinearLayout.LayoutParams(-1,dp(1)));
        LinearLayout footer=row();footer.setPadding(0,dp(10),0,0);
        importButton=footer("Импорт\nпрофиля","import",()->choose());footer.addView(importButton,new LinearLayout.LayoutParams(0,-2,1));
        footer.addView(footer("О приложении","info",()->about()),new LinearLayout.LayoutParams(0,-2,1));
        footer.addView(footer("Лицензии","license",()->licenses()),new LinearLayout.LayoutParams(0,-2,1));root.addView(footer);
        loadSummary();
    }
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);return l;}
    private TextView label(String text,int size,int color){TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setTextColor(color);return t;}
    private Button button(String text){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextColor(Theme.TEXT);b.setTextSize(16);b.setMinHeight(dp(52));b.setPadding(dp(14),dp(12),dp(14),dp(12));b.setBackground(Theme.card(this,false));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(10);b.setLayoutParams(p);return b;}
    private Button footer(String text,String icon,Runnable action){Button b=button(text);b.setTextSize(13);b.setSingleLine(false);b.setMaxLines(3);b.setMinHeight(dp(94));b.setPadding(dp(4),dp(8),dp(4),dp(8));b.setGravity(Gravity.CENTER);b.setBackgroundColor(android.graphics.Color.TRANSPARENT);b.setCompoundDrawables(null,Theme.icon(this,icon,28),null,null);b.setCompoundDrawablePadding(dp(7));b.setOnClickListener(v->action.run());return b;}
    private void post(Runnable action){runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())action.run();});}
    @Override public void onResume(){super.onResume();ui.removeCallbacks(refresh);ui.post(refresh);}
    @Override public void onPause(){ui.removeCallbacks(refresh);super.onPause();}
    @Override public void onDestroy(){cancelled.set(true);io.shutdown();super.onDestroy();}
    private boolean running(){return TunnelService.active||TunnelService.busy;}
    private void render(){
        if(status==null)return;
        String text=TunnelService.status;
        if(!text.contentEquals(status.getText())){
            status.setText(text);
            if(android.animation.ValueAnimator.areAnimatorsEnabled()){status.setAlpha(.65f);status.animate().alpha(1).setDuration(180).start();}
        }
        detail.setText(TunnelService.active?TunnelService.detail+"\n"+TunnelService.traffic:TunnelService.detail);
        connect.setText(running()?"Отключить":"Подключиться");connect.setEnabled(!importing&&(!TunnelService.busy||TunnelService.active));
        power.connected=TunnelService.state==TunnelHealth.State.CONNECTED;power.invalidateSelf();
        importButton.setEnabled(!running()&&!importing);profileLabel.setText("Профиль\n"+profileSummary);
        int n=running()?TunnelService.appliedExclusions:settings.excluded().size();routing.setText("Маршрутизация\n"+(n==0?"Весь трафик через VPN":"Без VPN: приложений — "+n));
        long t=TunnelService.connectedAt==0?0:(SystemClock.elapsedRealtime()-TunnelService.connectedAt)/1000;
        timer.setText(String.format(Locale.ROOT,"◷  Время сессии: %02d:%02d:%02d",t/3600,t/60%60,t%60));
    }
    private void loadSummary(){io.execute(()->{
        boolean exists=false;String summary="Не добавлен";
        try{exists=store.exists();if(exists){summary=store.load().endpoint;}}
        catch(Exception e){exists=false;summary="Не удалось прочитать";}
        final boolean ok=exists;final String value=summary;post(()->{stored=ok;profileSummary=value;render();});
    });}
    private void toggle(){
        if(running()){startService(new Intent(this,TunnelService.class).setAction(TunnelService.DISCONNECT));return;}
        if(!stored){choose();return;}
        if(!settings.accepted()){terms(true);return;}
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},3);else prepare();
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){super.onRequestPermissionsResult(code,permissions,results);if(code==3)prepare();}
    private void prepare(){try{Intent i=VpnService.prepare(this);if(i==null)start();else startActivityForResult(i,2);}catch(RuntimeException e){alert("Android не разрешил подготовить VPN.");}}
    private void start(){if(importing||running())return;try{startForegroundService(new Intent(this,TunnelService.class).setAction(TunnelService.CONNECT));}catch(RuntimeException e){alert("Не удалось запустить VPN-службу. Повторите из открытого приложения.");}}
    private void choose(){
        if(running()||importing){alert("Сначала отключите NVVPN.");return;}
        if(store.exists())new AlertDialog.Builder(this).setTitle("Заменить профиль?").setMessage("Один профиль хранится на этом устройстве. Старый будет заменён только после проверки и успешного сохранения нового. Сохраните исходный .conf в безопасном месте.")
            .setNegativeButton("Отмена",null).setPositiveButton("Выбрать файл",(d,w)->picker()).show();else picker();
    }
    private void picker(){try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),1);}catch(ActivityNotFoundException e){alert("На устройстве нет программы выбора файлов.");}}
    @Override public void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==2){if(result==RESULT_OK)start();else alert("Разрешение VPN не получено. Подключение не запускалось.");return;}
        if(result!=RESULT_OK||request!=1||data==null||data.getData()==null)return;
        if(running()){alert("Сначала отключите NVVPN и повторите импорт.");return;}
        importing=true;render();Uri uri=data.getData();
        io.execute(()->{
            String error=null;
            try(InputStream input=getContentResolver().openInputStream(uri);ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                if(input==null)throw new IOException();byte[] buffer=new byte[4096];int n;
                while((n=input.read(buffer))!=-1){if(bytes.size()+n>65536)throw new Profile.Invalid("Файл превышает 64 КБ.");bytes.write(buffer,0,n);}
                store.save(new String(bytes.toByteArray(),StandardCharsets.UTF_8));Diagnostics.record(this,Diagnostics.Event.PROFILE_IMPORTED);
            }catch(Profile.Invalid e){error=e.getMessage();}catch(Exception e){error="Не удалось открыть или сохранить профиль. Прежний профиль не заменён.";}
            if(error!=null)Diagnostics.record(this,Diagnostics.Event.PROFILE_REJECTED);
            final String message=error;post(()->{importing=false;if(message!=null)alert(message);else alert("Профиль сохранён. Подключение запускается только кнопкой на главном экране.");loadSummary();});
        });
    }
    private void alert(String message){new AlertDialog.Builder(this).setMessage(message).setPositiveButton("Закрыть",null).show();}
    private void show(String title,String message){TextView t=label(message,15,Theme.TEXT);t.setTextIsSelectable(true);t.setPadding(dp(20),dp(16),dp(20),dp(16));ScrollView s=new ScrollView(this);s.addView(t);new AlertDialog.Builder(this).setTitle(title).setView(s).setPositiveButton("Закрыть",null).show();}
    private String asset(String name){try(InputStream in=getAssets().open(name);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toString("UTF-8");}catch(IOException e){return "Документ недоступен. Обратитесь к комплекту исходников.";}}
    private boolean profileLocked(){
        if(importing||running()){alert("Дождитесь окончания операции и отключите NVVPN.");return true;}
        return false;
    }
    private void profilePage(){
        if(importing)return;
        if(!store.exists()){
            new AlertDialog.Builder(this).setTitle("Профиль не добавлен")
                .setItems(new String[]{"Импортировать .conf","Как подключиться"},(d,w)->{
                    if(w==0)choose();else show("Первое подключение",asset("QUICKSTART.txt"));
                }).setNegativeButton("Закрыть",null).show();return;
        }
        io.execute(()->{
            try{
                Profile p=store.load();
                String prior=store.previous(p);
                post(()->profileActions(p,prior));
            }catch(Exception e){post(()->new AlertDialog.Builder(this).setTitle("Профиль недоступен")
                .setMessage("Не удалось прочитать профиль. Можно повторить импорт исходного файла.")
                .setPositiveButton("Импортировать",(d,w)->choose()).setNegativeButton("Отмена",null).show());}
        });
    }
    private void profileActions(Profile p,String prior){
        List<String> actions=new ArrayList<>(Arrays.asList("Изменить IPv4","Заменить профиль из .conf","Удалить профиль","Как подключиться"));
        if(prior!=null)actions.add("Вернуть "+prior);
        new AlertDialog.Builder(this).setTitle("Основной профиль\n"+p.endpoint)
            .setItems(actions.toArray(new String[0]),(d,w)->{
                if(w==3){show("Первое подключение",asset("QUICKSTART.txt"));return;}
                if(profileLocked())return;
                switch(w){
                    case 0:editAddress(p);break;
                    case 1:choose();break;
                    case 2:new AlertDialog.Builder(this).setTitle("Удалить профиль с телефона?")
                        .setMessage("Основной · "+p.endpoint+"\n\nУдалятся профиль и предыдущий адрес. Для восстановления понадобится исходный .conf. Доступ на сервере и другие устройства сохранятся.")
                        .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(x,y)->applyProfile(p,null,false)).show();break;
                    case 4:confirmAddress(p,prior,true);break;
                }
            }).setNegativeButton("Закрыть",null).show();
    }
    private void editAddress(Profile p){
        EditText field=new EditText(this);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setSingleLine(true);field.setText(p.host());field.selectAll();
        field.setContentDescription("Публичный IPv4 сервера");
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Адрес подключения")
            .setMessage("Введите новый IPv4 того же сервера. Порт "+p.port()+" и ключи сохранятся.")
            .setView(field).setNegativeButton("Отмена",null).setPositiveButton("Далее",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String ip=field.getText().toString();
            try{p.changeHost(ip,false);}catch(Profile.Invalid e){field.setError(e.getMessage());return;}
            dialog.dismiss();confirmAddress(p,ip,false);
        }));
        dialog.show();
    }
    private void confirmAddress(Profile p,String ip,boolean undo){
        new AlertDialog.Builder(this).setTitle(undo?"Вернуть адрес?":"Сохранить адрес?")
            .setMessage(p.endpoint+"  →  "+ip+":"+p.port()+"\n\nVPN не запустится автоматически.")
            .setNegativeButton("Отмена",null).setPositiveButton(undo?"Вернуть":"Сохранить",(d,w)->applyProfile(p,ip,undo)).show();
    }
    private void applyProfile(Profile p,String ip,boolean undo){
        if(profileLocked())return;
        importing=true;render();
        io.execute(()->{
            String result;
            try{
                if(running())throw new Profile.Invalid("Сначала отключите NVVPN.");
                if(ip==null){store.delete(p);result="Профиль удалён с этого устройства.";}
                else{store.change(p,ip,undo);result="Адрес сохранён. Для проверки нажмите «Подключиться».";}
            }catch(Profile.Invalid e){result=e.getMessage();}
            catch(Exception e){result="Не удалось подтвердить изменение. Проверьте профиль перед подключением.";}
            final String message=result;
            post(()->{importing=false;loadSummary();alert(message);});
        });
    }
    private void settingsPage(){new AlertDialog.Builder(this).setTitle("Настройки NVVPN").setItems(new String[]{"Сервер и профиль · IPv4 и порт","Без VPN · приложения","Диагностика","Проверить обновления","Условия и конфиденциальность","О приложении","Лицензии и исходники"},(d,w)->{
        switch(w){case 0:profilePage();break;case 1:exclusions();break;case 2:diagnostics();break;case 3:checkUpdates();break;case 4:terms(false);break;case 5:about();break;default:licenses();}
    }).setNegativeButton("Закрыть",null).show();}
    private void exclusions(){
        if(running()){alert("Изменить исключения можно после отключения NVVPN. Уже открытые соединения приложения могут требовать его перезапуска.");return;}
        alertAppsLoading();
    }
    private void alertAppsLoading(){
        io.execute(()->{
            PackageManager pm=getPackageManager();Map<String,ApplicationInfo> map=new TreeMap<>();
            for(ResolveInfo r:pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)){
                ApplicationInfo a=r.activityInfo.applicationInfo;if(!a.packageName.equals(getPackageName()))map.put(a.packageName,a);
            }
            Set<String> chosen=settings.excluded();
            for(String name:chosen)try{map.put(name,pm.getApplicationInfo(name,0));}catch(PackageManager.NameNotFoundException ignored){}
            ArrayList<ApplicationInfo> apps=new ArrayList<>(map.values());apps.sort((a,b)->pm.getApplicationLabel(a).toString().compareToIgnoreCase(pm.getApplicationLabel(b).toString()));
            post(()->{
                LinearLayout panel=column();panel.setPadding(dp(16),dp(4),dp(16),dp(4));
                TextView hint=label("Весь трафик идёт через VPN, кроме выбранных приложений. Исключённое приложение использует обычную сеть, включая IPv6. Изменения — при следующем подключении.\n\nПоказаны приложения с иконкой запуска. Доменные исключения и режим YouTube пока не реализованы.",14,Theme.MUTED);panel.addView(hint);
                for(ApplicationInfo a:apps){CheckBox box=new CheckBox(this);box.setText(pm.getApplicationLabel(a));box.setTextColor(Theme.TEXT);box.setMinHeight(dp(56));box.setPadding(dp(8),dp(4),dp(8),dp(4));
                    Drawable icon=pm.getApplicationIcon(a);icon.setBounds(0,0,dp(30),dp(30));box.setCompoundDrawables(null,null,icon,null);box.setChecked(chosen.contains(a.packageName));
                    box.setOnCheckedChangeListener((b,on)->{if(on)chosen.add(a.packageName);else chosen.remove(a.packageName);});panel.addView(box);
                }
                ScrollView scroll=new ScrollView(this);scroll.addView(panel);new AlertDialog.Builder(this).setTitle("Без VPN").setView(scroll).setNegativeButton("Отмена",null)
                    .setNeutralButton("Очистить всё",(d,w)->{if(!running()){settings.excluded(Collections.emptySet());render();}})
                    .setPositiveButton("Сохранить",(d,w)->{if(running()){alert("Подключение уже началось. Список не изменён.");return;}settings.excluded(chosen);render();}).show();
            });
        });
    }
    private void terms(boolean accept){
        TextView text=label(asset("TERMS.txt"),14,Theme.TEXT);text.setPadding(dp(18),dp(12),dp(18),dp(12));ScrollView scroll=new ScrollView(this);scroll.addView(text);
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("Условия и конфиденциальность").setView(scroll).setNegativeButton(accept?"Не принимаю":"Закрыть",null);
        if(accept)dialog.setPositiveButton("Принимаю",(d,w)->{settings.accept();toggle();});dialog.show();
    }
    private void about(){show("О приложении","NVVPN · Семейный VPN\nAndroid "+BuildConfig.VERSION+(BuildConfig.DIAGNOSTIC?" · диагностическая сборка":"")+"\n\nAndroid 8.0+ · AmneziaWG 3.1\nОдин защищённый профиль · исключения приложений\n\nНет автоподключения и постоянного kill switch. После остановки VPN обычная сеть восстанавливается. Handshake и счётчики не гарантируют доступность всех сайтов.\n\nИспытания на физическом телефоне обязательны.\nКонтакт: tunnelnv@gmail.com");}
    private void licenses(){new AlertDialog.Builder(this).setTitle("Лицензии и исходники").setItems(new String[]{"Компоненты и уведомления","Лицензии (полные тексты)","Исходный код проекта"},(d,w)->{
        if(w==0)show("Компоненты",asset("COMPONENTS.txt"));else if(w==1)show("Лицензии",asset("THIRD-PARTY-NOTICES.txt"));else openUrl("https://github.com/tunnelnv-stack/NVVPN/releases/tag/android-v"+BuildConfig.VERSION);
    }).setNegativeButton("Закрыть",null).show();}
    private void openUrl(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(ActivityNotFoundException e){alert("Браузер не найден.");}}
    private void diagnostics(){String age=TunnelService.handshakeAge<0?"нет":TunnelService.handshakeAge+" с назад";
        String currentProbe=TunnelService.active&&probeSession==TunnelService.sessionId&&probeNetwork==TunnelService.networkRevision?probeResult:"DNS/HTTPS для текущего соединения ещё не проверены.";
        new AlertDialog.Builder(this).setTitle("Диагностика").setMessage("Handshake: "+age+"\n"+TunnelService.traffic+"\n"+currentProbe+"\n\nЖурнал: "+(Diagnostics.enabled()?"включён на 15 минут":"выключен")+". Автоматической отправки нет.")
            .setPositiveButton("Действия",(d,w)->new AlertDialog.Builder(this).setItems(new String[]{Diagnostics.enabled()?"Выключить журнал":"Включить журнал на 15 минут","Просмотреть журнал","Очистить журнал","Проверить DNS и HTTPS через VPN"},(x,n)->{
                if(n==0){Diagnostics.enable(!Diagnostics.enabled());diagnostics();}else if(n==1)io.execute(()->{try{String log=Diagnostics.read(this);post(()->show("Журнал",log));}catch(IOException e){post(()->alert("Не удалось прочитать журнал."));}});
                else if(n==2){Diagnostics.clear(this);diagnostics();}else new AlertDialog.Builder(this).setTitle("Проверить доступ через VPN?").setMessage("Приложение запросит example.com через DNS и HTTPS внутри текущей VPN-сети. Сайт увидит адрес выхода VPN. Проверка не измеряет скорость и не доказывает отсутствие всех утечек.").setNegativeButton("Отмена",null).setPositiveButton("Проверить",(a,b)->probe()).show();
            }).show()).setNegativeButton("Закрыть",null).show();
    }
    private void probe(){
        if(!TunnelService.active){alert("Сначала подключите NVVPN.");return;}
        final long session=TunnelService.sessionId,revision=TunnelService.networkRevision;
        io.execute(()->{
            String result;HttpURLConnection connection=null;
            try{
                ConnectivityManager cm=getSystemService(ConnectivityManager.class);Network vpn=cm.getActiveNetwork();NetworkCapabilities caps=cm.getNetworkCapabilities(vpn);
                if(vpn==null||caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)||!TunnelService.active)throw new IOException();
                if(vpn.getAllByName("example.com").length==0)throw new IOException();
                connection=(HttpURLConnection)vpn.openConnection(new URL("https://example.com/"));connection.setConnectTimeout(8000);connection.setReadTimeout(8000);connection.setInstanceFollowRedirects(false);
                int code=connection.getResponseCode();if(code<200||code>=400||!TunnelService.active||session!=TunnelService.sessionId||revision!=TunnelService.networkRevision||!vpn.equals(cm.getActiveNetwork()))throw new IOException();
                try(InputStream in=connection.getInputStream()){if(in.read()<0)throw new IOException();}
                result="DNS и HTTPS через текущий VPN: успешно.";Diagnostics.record(this,Diagnostics.Event.PROBE_OK);
            }catch(Exception e){result="DNS/HTTPS не подтверждены. Туннель не переключался.";Diagnostics.record(this,Diagnostics.Event.PROBE_FAILED);}finally{if(connection!=null)connection.disconnect();}
            final String message=result;post(()->{probeResult=message;probeSession=session;probeNetwork=revision;alert(message);});
        });
    }
    private void checkUpdates(){
        if(checking)return;checking=true;cancelled.set(false);
        AlertDialog progress=new AlertDialog.Builder(this).setTitle("Обновление Android").setMessage("Проверка отдельного Android-канала GitHub…").setNegativeButton("Отмена",(d,w)->cancelled.set(true)).create();progress.setOnCancelListener(d->cancelled.set(true));progress.show();
        io.execute(()->{
            try{UpdateManifest release=new AndroidUpdates(this,cancelled).check();post(()->{checking=false;progress.dismiss();if(cancelled.get())return;if(release==null)alert("Новых выпусков Android в отдельном тестовом канале нет. Выпуски Windows пропущены.");else new AlertDialog.Builder(this).setTitle("NVVPN Android "+release.version).setMessage("Подпись метаданных проверена. Скачать APK ("+(release.size/1048576)+" МБ)? Это тестовый Android-канал; установка потребует подтверждения Android.").setNegativeButton("Отмена",null).setPositiveButton("Скачать",(d,w)->download(release)).show();});}
            catch(Exception e){post(()->{checking=false;progress.dismiss();if(!cancelled.get())alert(AndroidUpdates.message(e));});}
        });
    }
    private void download(UpdateManifest release){
        if(checking)return;checking=true;cancelled.set(false);
        AlertDialog progress=new AlertDialog.Builder(this).setTitle("Загрузка APK").setMessage("Загрузка и проверка размера, SHA-256 и сертификата…").setNegativeButton("Отмена",(d,w)->cancelled.set(true)).create();progress.setOnCancelListener(d->cancelled.set(true));progress.show();
        io.execute(()->{
            try{AndroidUpdates updates=new AndroidUpdates(this,cancelled);updates.download(release);post(()->{checking=false;progress.dismiss();if(!cancelled.get())new AlertDialog.Builder(this).setTitle("APK проверен").setMessage("Android запросит разрешение установки. Отключите NVVPN перед обновлением. Профиль сохраняется при установке поверх приложения, без удаления.").setNegativeButton("Позже",null).setPositiveButton("Установить",(d,w)->install(release)).show();});}
            catch(Exception e){post(()->{checking=false;progress.dismiss();if(!cancelled.get())alert(AndroidUpdates.message(e));});}
        });
    }
    private void install(UpdateManifest release){
        if(running()){alert("Сначала отключите NVVPN, затем снова выполните проверку обновления.");return;}
        if(!getPackageManager().canRequestPackageInstalls()){
            new AlertDialog.Builder(this).setMessage("Разрешите установку из NVVPN в настройках Android. Затем повторите проверку обновления; установка автоматически не начнётся.").setNegativeButton("Отмена",null).setPositiveButton("Настройки",(d,w)->{try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));}catch(ActivityNotFoundException e){alert("Откройте разрешение установки в настройках Android вручную.");}}).show();return;
        }
        io.execute(()->{
            try{new AndroidUpdates(this,new AtomicBoolean()).verifyDownloaded(release);post(()->{
                if(running()){alert("Отключите NVVPN перед установкой.");return;}
                Uri uri=Uri.parse("content://"+getPackageName()+".updates/verified.apk");Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try{startActivity(intent);}catch(RuntimeException e){alert("Не удалось открыть системный установщик.");}
            });}catch(Exception e){post(()->alert("Проверка APK перед установкой не пройдена."));}
        });
    }
}
