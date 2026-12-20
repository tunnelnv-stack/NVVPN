package net.finlandvpn.client;
import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import org.amnezia.awg.GoBackend;
import java.util.concurrent.*;

public final class TunnelService extends VpnService {
    static final String CONNECT="net.finlandvpn.CONNECT",DISCONNECT="net.finlandvpn.DISCONNECT";
    static volatile boolean active,busy;
    static volatile TunnelHealth.State state=TunnelHealth.State.DISCONNECTED;
    static volatile String status="Не подключён",detail="Нажмите, чтобы подключиться",traffic="";
    static volatile long connectedAt,rxBytes,txBytes,handshakeAge=-1;
    static volatile long sessionId,networkRevision;
    static volatile int appliedExclusions;
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    private int handle=-1;
    private long started;
    private ScheduledFuture<?> monitor;
    private volatile boolean destroyed,stopping;
    private ConnectivityManager connectivity;
    private ConnectivityManager.NetworkCallback callback;
    private boolean hadNetwork;
    private String physicalSnapshot="";
    private final TunnelHealth.PathProof pathProof=new TunnelHealth.PathProof();
    private String lastNotification="";
    @Override public void onCreate(){
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("vpn","VPN-подключение",NotificationManager.IMPORTANCE_LOW));
        connectivity=getSystemService(ConnectivityManager.class);
    }
    private Notification notification(){
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent disconnect=PendingIntent.getService(this,1,new Intent(this,TunnelService.class).setAction(DISCONNECT),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,"vpn").setSmallIcon(R.drawable.ic_vpn).setContentTitle("NVVPN").setContentText(status).setContentIntent(open)
            .setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_SERVICE).addAction(new Notification.Action.Builder(null,"Отключить",disconnect).build()).build();
    }
    private void notifyStatus(){if(!lastNotification.equals(status)){lastNotification=status;getSystemService(NotificationManager.class).notify(1,notification());}}
    private void enqueue(Runnable r){if(!destroyed&&!worker.isShutdown())try{worker.execute(r);}catch(RejectedExecutionException ignored){}}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null){if(!active&&!busy)stopSelf(startId);return START_NOT_STICKY;}
        if(DISCONNECT.equals(intent.getAction())){
            stopping=true;busy=true;state=TunnelHealth.State.DISCONNECTING;status="Отключение…";
            enqueue(()->stop("Не подключён",Diagnostics.Event.USER_STOP));
        }else if(CONNECT.equals(intent.getAction())&&!active&&!busy&&!stopping){
            busy=true;state=TunnelHealth.State.CONNECTING;status="Подключение…";detail="Создание защищённого туннеля";
            try{startForeground(1,notification());enqueue(this::connect);}
            catch(RuntimeException e){busy=false;state=TunnelHealth.State.ERROR;status="Ошибка подключения";detail="Android не разрешил запуск VPN-службы.";stopSelf();}
        }else if(!active&&!busy)stopSelf(startId);
        return START_NOT_STICKY;
    }
    private void connect(){
        if(destroyed||stopping){busy=false;return;}
        Diagnostics.record(this,Diagnostics.Event.CONNECT_REQUEST);
        try{
            if(!new Settings(this).accepted()||VpnService.prepare(this)!=null)throw new IllegalStateException();
            Profile profile=new ProfileStore(this).load();
            GoBackend.awgVersion(); // Load/validate native linkage before detaching a TUN fd.
            Builder b=new Builder().setSession("NVVPN").setMtu(profile.mtu).addAddress(profile.address,32).addRoute("0.0.0.0",0).setBlocking(true);
            // IPv6 remains blocked for covered apps; no allowFamily or allowBypass.
            for(String dns:profile.dns)b.addDnsServer(dns);
            appliedExclusions=0;
            for(String name:new Settings(this).excluded()){
                if(name.equals(getPackageName()))continue;
                try{b.addDisallowedApplication(name);appliedExclusions++;}catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
            }
            b.setConfigureIntent(PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE));
            // Preserve default metering: mobile transport must not be falsely unmetered.
            b.setUnderlyingNetworks(null);
            String config=profile.userspace();
            physicalSnapshot=physicalSnapshot();
            try(ParcelFileDescriptor tun=b.establish()){
                if(tun==null)throw new IllegalStateException();
                handle=GoBackend.awgTurnOn("NVVPN",tun.detachFd(),config);
            }
            if(handle<0)throw new IllegalStateException();
            protectTransport();
            if(stopping||destroyed){stop("Не подключён",Diagnostics.Event.USER_STOP);return;}
            active=true;busy=false;started=SystemClock.elapsedRealtime();connectedAt=0;
            sessionId=started;networkRevision=0;
            Diagnostics.record(this,Diagnostics.Event.INTERFACE_UP);
            callback=new ConnectivityManager.NetworkCallback(){
                @Override public void onAvailable(Network n){enqueue(()->networkChanged());}
                @Override public void onLost(Network n){enqueue(()->networkChanged());}
                @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities caps){enqueue(()->networkChanged());}
            };
            connectivity.registerNetworkCallback(new NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(),callback);
            hadNetwork=physicalNetwork();networkChanged();
            monitor=worker.scheduleWithFixedDelay(this::poll,0,2,TimeUnit.SECONDS);
        }catch(Exception|LinkageError e){stop("Ошибка подключения",Diagnostics.Event.CONNECTION_FAILED);}
    }
    private void protectTransport(){
        int fd4=GoBackend.awgGetSocketV4(handle),fd6=GoBackend.awgGetSocketV6(handle);
        if(fd4<0||!protect(fd4)||(fd6>=0&&!protect(fd6)))throw new IllegalStateException();
    }
    private boolean physicalNetwork(){
        for(Network n:connectivity.getAllNetworks()){
            NetworkCapabilities c=connectivity.getNetworkCapabilities(n);
            if(c!=null&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))return true;
        }return false;
    }
    private String physicalSnapshot(){
        java.util.TreeSet<String> networks=new java.util.TreeSet<>();
        for(Network n:connectivity.getAllNetworks()){
            NetworkCapabilities c=connectivity.getNetworkCapabilities(n);
            if(c!=null&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))
                networks.add(n.toString()+":"+c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)+":"+c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED));
        }
        return networks.toString();
    }
    private void networkChanged(){
        if(handle<0||stopping||destroyed)return;
        try{
            boolean present=physicalNetwork();
            String snapshot=physicalSnapshot();
            if(!snapshot.equals(physicalSnapshot)){
                physicalSnapshot=snapshot;networkRevision++;
                pathProof.changed(TunnelHealth.Counters.parse(GoBackend.awgGetConfig(handle)));
                started=SystemClock.elapsedRealtime();
            }
            // Protected unbound sockets use the default physical network. Keep TUN throughout
            // handoff instead of temporarily restoring direct routes by tearing it down.
            setUnderlyingNetworks(present?null:new Network[0]);protectTransport();
            if(present!=hadNetwork){Diagnostics.record(this,present?Diagnostics.Event.NETWORK_AVAILABLE:Diagnostics.Event.NO_NETWORK);started=SystemClock.elapsedRealtime();hadNetwork=present;}
            poll();
        }catch(Exception|LinkageError e){stop("Ошибка подключения",Diagnostics.Event.CONNECTION_FAILED);}
    }
    private void poll(){
        if(handle<0||stopping||destroyed)return;
        try{
            // Secret native config is never returned to the UI, logged or included in errors.
            TunnelHealth.Counters c=TunnelHealth.Counters.parse(GoBackend.awgGetConfig(handle));
            long now=System.currentTimeMillis()/1000;boolean network=physicalNetwork();
            rxBytes=c.rx;txBytes=c.tx;handshakeAge=c.handshake>0?Math.max(0,now-c.handshake):-1;
            boolean pathConfirmed=pathProof.observe(c);
            TunnelHealth.State next=TunnelHealth.evaluate(c,now,SystemClock.elapsedRealtime()-started,network,pathConfirmed);
            if(next==TunnelHealth.State.CONNECTED&&state!=next)Diagnostics.record(this,Diagnostics.Event.PEER_CONFIRMED);
            state=next;
            if(next==TunnelHealth.State.CONNECTED){
                if(connectedAt==0)connectedAt=SystemClock.elapsedRealtime();status="Подключён";detail="Handshake подтверждён · есть обмен\nДоступ к сайтам — в диагностике";
            }else if(!network){status="Подключение…";detail="Нет сети · туннель сохранён";
            }else if(next==TunnelHealth.State.ERROR){status="Ошибка подключения";detail="Нет подтверждённого обмена. Проверьте профиль и сеть. Можно отключить туннель.";
            }else{status="Подключение…";detail=pathConfirmed?"Ожидание ответа и данных сервера":"Сеть изменилась · ожидаем новый обмен";}
            traffic=String.format(java.util.Locale.ROOT,"↓ %.1f МБ   ↑ %.1f МБ",c.rx/1048576d,c.tx/1048576d);notifyStatus();
        }catch(Exception|LinkageError e){state=TunnelHealth.State.ERROR;status="Ошибка подключения";detail="Не удалось получить состояние движка. Отключите туннель и повторите.";notifyStatus();}
    }
    private void stop(String message,Diagnostics.Event event){
        if(monitor!=null){monitor.cancel(false);monitor=null;}
        if(callback!=null){try{connectivity.unregisterNetworkCallback(callback);}catch(RuntimeException ignored){}callback=null;}
        if(handle>=0){int old=handle;handle=-1;try{GoBackend.awgTurnOff(old);}catch(Exception|LinkageError ignored){}}
        Diagnostics.record(this,event);active=false;busy=false;connectedAt=0;rxBytes=txBytes=0;handshakeAge=-1;traffic="";
        state=event==Diagnostics.Event.CONNECTION_FAILED?TunnelHealth.State.ERROR:TunnelHealth.State.DISCONNECTED;
        status=message;detail=state==TunnelHealth.State.ERROR?"Проверьте профиль и разрешение Android VPN.":"Нажмите, чтобы подключиться";
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onRevoke(){stopping=true;busy=true;enqueue(()->stop("Разрешение VPN отозвано",Diagnostics.Event.REVOKED));}
    @Override public void onDestroy(){
        destroyed=true;stopping=true;
        if(!worker.isShutdown()){worker.execute(()->{if(handle>=0)stop("Не подключён",Diagnostics.Event.SERVICE_DESTROYED);else {active=false;busy=false;}});worker.shutdown();}
        super.onDestroy();
    }
}
