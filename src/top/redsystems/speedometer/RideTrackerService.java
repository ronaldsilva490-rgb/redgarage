package top.redsystems.speedometer;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.IBinder;
import android.os.Looper;

/** Foreground GNSS capture keeps an explicitly started trip alive with the screen off. */
public final class RideTrackerService extends Service implements LocationListener {
    public static volatile boolean running=false;
    public static volatile String rideId=null;
    public static volatile long startedAt=0;
    public static volatile float maxSpeed=0;
    public static volatile double distanceMeters=0;
    private LocationManager manager;
    private GpsRideStore store;
    private Location previous;
    private long lastAccuracySpeedAt=0;

    @Override public void onCreate(){super.onCreate();manager=(LocationManager)getSystemService(LOCATION_SERVICE);store=new GpsRideStore(this);}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent!=null&&"stop".equals(intent.getAction())){finish();return START_NOT_STICKY;}
        if(intent==null||!intent.hasExtra("rideId")){stopSelf();return START_NOT_STICKY;}
        rideId=intent.getStringExtra("rideId");startedAt=intent.getLongExtra("startedAt",System.currentTimeMillis());maxSpeed=0;distanceMeters=0;running=true;
        NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel("gps_trip","RED Garage GPS",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
        Intent stop=new Intent(this,RideTrackerService.class).setAction("stop");PendingIntent stopPending=PendingIntent.getService(this,1,stop,PendingIntent.FLAG_IMMUTABLE);
        Notification notification=new Notification.Builder(this,"gps_trip").setSmallIcon(android.R.drawable.ic_menu_compass).setContentTitle("RED Garage · passeio gravando").setContentText("Velocidade e tempo salvos no celular; sem coordenadas").setContentIntent(open).addAction(new Notification.Action.Builder(null,"Encerrar",stopPending).build()).setOngoing(true).build();
        if(Build.VERSION.SDK_INT>=29)startForeground(22,notification,android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);else startForeground(22,notification);
        try{if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)manager.requestLocationUpdates(LocationManager.GPS_PROVIDER,0,0,this,Looper.getMainLooper());else finish();}catch(SecurityException|IllegalArgumentException e){finish();}
        return START_STICKY;
    }
    @Override public void onLocationChanged(Location loc){if(!running||rideId==null)return;long now=System.currentTimeMillis();float speed=Float.NaN,accuracy=-1;
        if(loc.hasSpeed()){speed=Math.max(0,loc.getSpeed()*3.6f);if(loc.hasSpeedAccuracy())accuracy=loc.getSpeedAccuracyMetersPerSecond()*3.6f;maxSpeed=Math.max(maxSpeed,speed);}
        boolean positionTrusted=loc.hasAccuracy()&&loc.getAccuracy()<=35;float segment=0;if(positionTrusted&&previous!=null){long dt=loc.getTime()-previous.getTime();float d=previous.distanceTo(loc);if(dt>0&&dt<=3000&&d<150){segment=d;distanceMeters+=d;}}
        if(Float.isFinite(speed)&&(lastAccuracySpeedAt==0||now-lastAccuracySpeedAt>=750)){try{store.append(rideId,Math.max(0,now-startedAt),speed,accuracy,segment);lastAccuracySpeedAt=now;}catch(Exception ignored){}}
        previous=positionTrusted?new Location(loc):null;
    }
    private void finish(){String id=rideId;try{if(manager!=null)manager.removeUpdates(this);}catch(Exception ignored){}try{if(store!=null&&id!=null)store.finish(id,false);}catch(Exception ignored){}running=false;rideId=null;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
    @Override public void onTaskRemoved(Intent rootIntent){if(running)finish();super.onTaskRemoved(rootIntent);}
    @Override public void onDestroy(){if(running)finish();if(store!=null)store.close();super.onDestroy();}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onProviderEnabled(String provider){}
    @Override public void onProviderDisabled(String provider){}
    @Override public void onStatusChanged(String provider,int status,android.os.Bundle extras){}
}
