package top.redsystems.speedometer;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.LinearGradient;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.net.Uri;
import android.media.ExifInterface;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import top.redsystems.garage.BridgeService;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** RED Garage single-screen motorcycle cockpit: GPS speed + read-only Athlon telemetry. */
public final class MainActivity extends Activity implements LocationListener {
    private static final float APP_RPM_MAX=10000f;
    private static final int BG=0xff07070a, CARD=0xff18060b, LABEL=0xffc9b0b6, REDLINE=0xff8a1226, WHITE=0xffffffff;
    private static int BORDER=0xff4a0d17, NEON=0xffff1f3d, RED_TEXT=0xffff5468, OFF=0xff2e0910;
    private static final String[] UI_THEME_NAMES={"RED","ICE","AMBER","VIOLET","WHITE"};
    private static final int[][] UI_THEMES={
        {0xff4a0d17,0xffff1f3d,0xffff5468,0xff2e0910},
        {0xff07526a,0xff16c8f4,0xff78e6ff,0xff08212a},
        {0xff644014,0xffffb52e,0xffffd27e,0xff281b09},
        {0xff4d2876,0xffb264ff,0xffd8a7ff,0xff21102f},
        {0xff525c66,0xffe5edf4,0xffffffff,0xff20252a}
    };
    private static int uiThemeIndex=0;
    private static void applyUiTheme(int index){uiThemeIndex=Math.max(0,Math.min(UI_THEMES.length-1,index));int[] theme=UI_THEMES[uiThemeIndex];BORDER=theme[0];NEON=theme[1];RED_TEXT=theme[2];OFF=theme[3];}
    private static final int[] GPS_SIGNAL_COLORS={0xffff3b30,0xffff9f0a,0xffffd60a,0xff32d74b};
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService network=Executors.newFixedThreadPool(2);
    private final ArrayDeque<Long> gpsCallbackIntervals=new ArrayDeque<>();
    private final ArrayList<RideRow> rideRows=new ArrayList<>();
    private GpsRideStore rideStore;
    private LocationManager locationManager;
    private Cockpit cockpit;
    private Location previous,currentLocation;
    private GnssStatus.Callback gnssCallback;
    private volatile String rideSyncState="Sincronizado";
    private String rideId=null,selectedRide=null;
    private int overlay=0,gpsSatellites=0,gpsVisibleSatellites=0;
    private boolean tracking=false,locationStarted=false,disposed=false,syncBusy=false,bluetoothEnablePrompt=false,demoMode=false;
    private long startedAt=0,activeMillis=0,lastFixAt=0,lastGoodSpeedAt=0,lastRideSync=0,touchDownAt=0,demoStartedAt=0;
    private long lastGpsCallbackElapsed=0;
    private float filtered=Float.NaN,maxSpeed=0,speedAccuracy=Float.NaN,positionAccuracy=Float.NaN;
    // These two values belong to the current app session only; they are never restored from ride history.
    private float sessionTopSpeedKmh=0;
    private double sessionDistanceMeters=0;
    private Location sessionPreviousLocation;
    private float allTimeGpsTopSpeedKmh=0,demoSessionTopSpeedKmh=0;
    private double demoSessionDistanceMeters=0;
    private long demoStatsLastAt=0;
    private float gpsIntervalAverageMs=Float.NaN;
    private double distanceMeters=0;
    private static final int WALLPAPER_PICK_REQUEST=13;
    private String wallpaperUriValue="";
    private Bitmap wallpaperBitmap;
    private float wallpaperOpacity=.60f,wallpaperZoom=1f,wallpaperPanX=0f,wallpaperPanY=0f;
    private boolean wallpaperLoading=false;
    private boolean maxBrightnessOnStartup=true;
    private String otaUiStatus="TOQUE PARA BUSCAR UMA VERSÃO NOVA";
    private String appVersionName="";
    private volatile boolean closingGarage=false;

    private final Runnable clock=new Runnable(){public void run(){
        long now=System.currentTimeMillis();
        if(demoMode)updateDemoSessionMetrics();
        if(lastFixAt==0||now-lastFixAt>2500)filtered=Float.NaN;
        if(tracking&&RideTrackerService.running){maxSpeed=RideTrackerService.maxSpeed;distanceMeters=RideTrackerService.distanceMeters;if(rideId==null)rideId=RideTrackerService.rideId;}
        else if(tracking&&rideId!=null&&now-startedAt>5000){tracking=false;rideStore.finish(rideId,true);rideId=null;syncPendingRides();}
        if(cockpit!=null)cockpit.invalidate();
        if(!tracking&&SystemClock.elapsedRealtime()-lastRideSync>30000){lastRideSync=SystemClock.elapsedRealtime();syncPendingRides();}
        handler.postDelayed(this,250);
    }};

    @Override public void onCreate(Bundle state){super.onCreate(state);try{appVersionName=getPackageManager().getPackageInfo(getPackageName(),0).versionName;}catch(Exception ignored){appVersionName="?";}
        applyUiTheme(getPreferences(MODE_PRIVATE).getInt("ui_theme",0));
        RpmPalette.setColorMode(getPreferences(MODE_PRIVATE).getInt("rpm_color_mode",0));
        maxBrightnessOnStartup=getPreferences(MODE_PRIVATE).getBoolean("max_brightness_startup",true);
        allTimeGpsTopSpeedKmh=getPreferences(MODE_PRIVATE).getFloat("all_time_gps_top_speed_kmh",0f);
        getWindow().setStatusBarColor(Color.BLACK);getWindow().setNavigationBarColor(Color.BLACK);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(maxBrightnessOnStartup)setWindowBrightness(1f);
        WindowManager.LayoutParams windowParams=getWindow().getAttributes();windowParams.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;getWindow().setAttributes(windowParams);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        RpmPalette.load(this);
        rideStore=new GpsRideStore(this);
        if(!RideTrackerService.running)recoverOpenRides();else{tracking=true;rideId=RideTrackerService.rideId;startedAt=RideTrackerService.startedAt;maxSpeed=RideTrackerService.maxSpeed;distanceMeters=RideTrackerService.distanceMeters;}
        refreshRides();if(!tracking&&!rideRows.isEmpty()){distanceMeters=rideRows.get(0).distance;maxSpeed=(float)rideRows.get(0).max;}
        locationManager=(LocationManager)getSystemService(LOCATION_SERVICE);cockpit=new Cockpit();setContentView(cockpit);handler.post(clock);syncPendingRides();
        loadSavedWallpaper();
        // Start GNSS before asking for Bluetooth permissions. On a fresh install,
        // the Bluetooth dialog used to block the first GPS request and delay the fix.
        if(hasLocationPermission()){startGps();startBluetoothFlow();}
        else requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},10);
    }
    private void setWindowBrightness(float brightness){WindowManager.LayoutParams params=getWindow().getAttributes();params.screenBrightness=brightness;getWindow().setAttributes(params);}
    private boolean hasBluetoothPermissions(){return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED&&checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;}
    private void startBluetoothFlow(){
        if(closingGarage)return;
        if(!hasBluetoothPermissions()){
            BridgeService.status="Permissão Bluetooth necessária";if(cockpit!=null)cockpit.invalidate();
            String[] permissions={Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.POST_NOTIFICATIONS};
            requestPermissions(permissions,11);return;
        }
        BluetoothManager manager=getSystemService(BluetoothManager.class);BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
        if(adapter==null){BridgeService.status="Este celular não oferece Bluetooth LE";if(cockpit!=null)cockpit.invalidate();ensureGpsPermission();return;}
        if(!adapter.isEnabled()){
            BridgeService.status="Bluetooth desligado · toque para ativar";if(cockpit!=null)cockpit.invalidate();
            if(!bluetoothEnablePrompt){bluetoothEnablePrompt=true;try{startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),12);}catch(Exception e){bluetoothEnablePrompt=false;BridgeService.status="Não foi possível abrir o Bluetooth";}}
            return;
        }
        if(!BridgeService.running){BridgeService.status="Buscando ATHLON_76551…";Intent intent=new Intent(this,BridgeService.class).putExtra("token",top.redsystems.garage.Vault.load(this));try{startForegroundService(intent);}catch(Exception e){BridgeService.status="Falha ao iniciar Bluetooth: "+e.getMessage();}}
        ensureGpsPermission();if(cockpit!=null)cockpit.invalidate();
    }
    private void ensureGpsPermission(){if(hasLocationPermission()){if(!locationStarted)startGps();}else requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},10);}
    private boolean hasLocationPermission(){return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
    private void startGps(){if(!hasLocationPermission())return;try{
        locationStarted=true;locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,0,0,this,Looper.getMainLooper());
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED){gnssCallback=new GnssStatus.Callback(){@Override public void onSatelliteStatusChanged(GnssStatus s){int used=0;for(int i=0;i<s.getSatelliteCount();i++)if(s.usedInFix(i))used++;gpsVisibleSatellites=s.getSatelliteCount();gpsSatellites=used;if(cockpit!=null)cockpit.postInvalidate();}};locationManager.registerGnssStatusCallback(gnssCallback,handler);}
    }catch(SecurityException|IllegalArgumentException e){locationStarted=false;}}
    @Override public void onLocationChanged(Location loc){long now=System.currentTimeMillis(),callbackElapsed=SystemClock.elapsedRealtime();lastFixAt=now;currentLocation=new Location(loc);positionAccuracy=loc.hasAccuracy()?loc.getAccuracy():Float.NaN;speedAccuracy=loc.hasSpeedAccuracy()?loc.getSpeedAccuracyMetersPerSecond()*3.6f:Float.NaN;
        if(lastGpsCallbackElapsed>0){long interval=callbackElapsed-lastGpsCallbackElapsed;if(interval>0&&interval<=5000){gpsCallbackIntervals.addLast(interval);while(gpsCallbackIntervals.size()>8)gpsCallbackIntervals.removeFirst();long total=0;for(long sample:gpsCallbackIntervals)total+=sample;gpsIntervalAverageMs=(float)total/gpsCallbackIntervals.size();}else{gpsCallbackIntervals.clear();gpsIntervalAverageMs=Float.NaN;}}lastGpsCallbackElapsed=callbackElapsed;
        if(loc.hasSpeed()){float raw=Math.max(0,loc.getSpeed()*3.6f);filtered=raw<1?0:raw;lastGoodSpeedAt=now;if(raw>maxSpeed)maxSpeed=raw;}else{filtered=Float.NaN;lastGoodSpeedAt=0;}
        boolean positionTrusted=loc.hasAccuracy()&&loc.getAccuracy()<=35;
        // Independent from Trip A recording: keep the best GPS speed and distance since this app session began.
        if(positionTrusted){
            if(loc.hasSpeed()&&Float.isFinite(loc.getSpeed())){
                float gpsKmh=Math.max(0,loc.getSpeed()*3.6f);
                if(gpsKmh<=300f){if(gpsKmh>sessionTopSpeedKmh)sessionTopSpeedKmh=gpsKmh;if(gpsKmh>allTimeGpsTopSpeedKmh){allTimeGpsTopSpeedKmh=gpsKmh;getPreferences(MODE_PRIVATE).edit().putFloat("all_time_gps_top_speed_kmh",allTimeGpsTopSpeedKmh).apply();}}
            }
            if(sessionPreviousLocation!=null){long dt=loc.getTime()-sessionPreviousLocation.getTime();float segment=sessionPreviousLocation.distanceTo(loc);float maxPlausible=dt>0?Math.max(60f,dt/1000f*75f):0;
                if(dt>0&&dt<=10000&&segment>=2.5f&&segment<=maxPlausible&&loc.hasSpeed()&&loc.getSpeed()>=2.0f)sessionDistanceMeters+=segment;
            }
            sessionPreviousLocation=new Location(loc);
        }else sessionPreviousLocation=null;
        if(tracking&&positionTrusted&&previous!=null){long dt=loc.getTime()-previous.getTime();float segment=previous.distanceTo(loc);if(dt>0&&dt<=3000&&segment<150)distanceMeters+=segment;}
        if(tracking&&RideTrackerService.running){maxSpeed=RideTrackerService.maxSpeed;distanceMeters=RideTrackerService.distanceMeters;}
        previous=positionTrusted?new Location(loc):null;if(cockpit!=null)cockpit.invalidate();
    }
    private String fmt(float v){NumberFormat n=NumberFormat.getNumberInstance(new Locale("pt","BR"));n.setMaximumFractionDigits(1);n.setMinimumFractionDigits(1);return n.format(v);}
    private String fmtDemoDistance(float v){NumberFormat n=NumberFormat.getNumberInstance(new Locale("pt","BR"));n.setMaximumFractionDigits(2);n.setMinimumFractionDigits(2);return n.format(v);}
    private void updateDemoSessionMetrics(){long now=SystemClock.elapsedRealtime();if(demoStatsLastAt==0){demoStatsLastAt=now;return;}long dt=Math.max(0,Math.min(1000,now-demoStatsLastAt));demoStatsLastAt=now;double speed=0;try{speed=cockpit==null?0:cockpit.demoTrack(cockpit.demoTime(),cockpit.demoSpeeds);}catch(Exception ignored){}if(Double.isFinite(speed)){demoSessionTopSpeedKmh=Math.max(demoSessionTopSpeedKmh,(float)speed);demoSessionDistanceMeters+=Math.max(0,speed)*dt/3600d;}}
    private void toggleTrip(){if(!tracking){maxSpeed=0;distanceMeters=0;activeMillis=0;previous=null;tracking=true;startedAt=System.currentTimeMillis();rideId=rideStore.start();Intent s=new Intent(this,RideTrackerService.class).putExtra("rideId",rideId).putExtra("startedAt",startedAt);try{startForegroundService(s);}catch(Exception e){rideStore.finish(rideId,true);tracking=false;rideId=null;android.widget.Toast.makeText(this,"Não foi possível iniciar a gravação GPS",android.widget.Toast.LENGTH_LONG).show();}}else{activeMillis+=System.currentTimeMillis()-startedAt;tracking=false;try{startService(new Intent(this,RideTrackerService.class).setAction("stop"));}catch(Exception ignored){}rideStore.finish(rideId,false);rideId=null;syncPendingRides();}if(cockpit!=null)cockpit.invalidate();}
    private static final class RideRow{String id;long started,duration;double distance,max;int samples;boolean synced;}
    private void recoverOpenRides(){try{rideStore.recoverOpen();}catch(Exception ignored){}}
    private void refreshRides(){rideRows.clear();try(Cursor c=rideStore.list()){while(c.moveToNext()){RideRow r=new RideRow();r.id=c.getString(0);r.started=c.getLong(1);r.duration=c.getLong(3);r.distance=c.getDouble(4);r.max=c.getDouble(5);r.samples=c.getInt(6);r.synced=c.getInt(8)!=0;rideRows.add(r);}}catch(Exception ignored){}}
    private void syncPendingRides(){synchronized(this){if(syncBusy||disposed)return;syncBusy=true;}network.execute(()->{try{for(int n=0;n<10;n++){Cursor pending=rideStore.pending();if(!pending.moveToFirst()){pending.close();rideSyncState="VM sincronizada";break;}String id=pending.getString(0);long started=pending.getLong(1),ended=pending.getLong(2),duration=pending.getLong(3);double distance=pending.getDouble(4),max=pending.getDouble(5);int total=pending.getInt(6);pending.close();rideSyncState="Sincronizando com a VM";
        int through=-1;try{through=api("GET","gps-rides/"+id+"?after=-1",null).getJSONObject("ride").getInt("through");}catch(Exception ignored){}
        if(total==0){api("POST","gps-rides/sync",rideDocument(id,started,ended,duration,distance,max,0,new JSONArray()));rideStore.markSynced(id);continue;}
        while(through<total-1){JSONArray batch=new JSONArray();try(Cursor rows=rideStore.samples(id)){rows.moveToPosition(through);for(int i=0;i<100&&rows.moveToNext();i++){JSONObject x=new JSONObject().put("index",rows.getInt(0)).put("elapsedMs",rows.getLong(1)).put("capturedAt",java.time.Instant.ofEpochMilli(rows.getLong(2)).toString()).put("speedKmh",rows.getDouble(3)).put("speedAccuracyKmh",rows.isNull(4)?JSONObject.NULL:Math.min(500,rows.getDouble(4)));batch.put(x);}}
            JSONObject ack=api("POST","gps-rides/sync",rideDocument(id,started,ended,duration,distance,max,total,batch));through=ack.getInt("through");if(ack.optBoolean("complete"))break;if(batch.length()==0)throw new IllegalStateException("Amostras locais incompletas");}
        if(through>=total-1)rideStore.markSynced(id);
    }}catch(Exception e){rideSyncState="Offline · cópia preservada no Poco";}finally{synchronized(this){syncBusy=false;}runOnUiThread(()->{refreshRides();if(cockpit!=null)cockpit.invalidate();});}});}
    private JSONObject rideDocument(String id,long started,long ended,long duration,double distance,double max,int total,JSONArray samples)throws Exception{return new JSONObject().put("id",id).put("startedAt",java.time.Instant.ofEpochMilli(started).toString()).put("endedAt",java.time.Instant.ofEpochMilli(ended).toString()).put("durationMs",duration).put("distanceM",distance).put("maxSpeedKmh",max).put("totalSamples",total).put("samples",samples);}
    private JSONObject api(String method,String route,JSONObject body)throws Exception{HttpURLConnection c=(HttpURLConnection)new URL("https://redsystems.top/athlon/api/"+route).openConnection();try{c.setConnectTimeout(3000);c.setReadTimeout(4000);c.setRequestMethod(method);c.setUseCaches(false);if(body!=null){byte[] data=body.toString().getBytes(StandardCharsets.UTF_8);c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");c.setFixedLengthStreamingMode(data.length);try(OutputStream out=c.getOutputStream()){out.write(data);}}int status=c.getResponseCode();if(status<200||status>=300)throw new java.io.IOException("HTTP "+status);try(InputStream in=c.getInputStream()){java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));}}finally{c.disconnect();}}
    private void shareCsv(String id){try{StringBuilder csv=new StringBuilder("# RED Garage GPS session ").append(id).append("\nindex,elapsed_ms,captured_at,speed_kmh,speed_accuracy_kmh\n");try(Cursor c=rideStore.samples(id)){while(c.moveToNext()){csv.append(c.getInt(0)).append(',').append(c.getLong(1)).append(',').append(java.time.Instant.ofEpochMilli(c.getLong(2))).append(',').append(String.format(Locale.ROOT,"%.2f",c.getDouble(3))).append(',');if(!c.isNull(4))csv.append(String.format(Locale.ROOT,"%.2f",c.getDouble(4)));csv.append('\n');}}Intent send=new Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_SUBJECT,"RED Garage GPS · "+id).putExtra(Intent.EXTRA_TEXT,csv.toString());startActivity(Intent.createChooser(send,"Exportar sessão CSV"));}catch(Exception e){android.widget.Toast.makeText(this,"Não foi possível exportar",android.widget.Toast.LENGTH_SHORT).show();}}
    private void vibrateFeatureSwitch(){try{Vibrator vibrator=getSystemService(Vibrator.class);if(vibrator!=null&&vibrator.hasVibrator())vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0,100,45,130},new int[]{0,255,0,255},-1));}catch(Exception ignored){}}

    private void loadSavedWallpaper(){android.content.SharedPreferences prefs=getPreferences(MODE_PRIVATE);wallpaperUriValue=prefs.getString("wallpaper_uri","");wallpaperOpacity=prefs.getFloat("wallpaper_opacity",.60f);wallpaperZoom=prefs.getFloat("wallpaper_zoom",1f);wallpaperPanX=prefs.getFloat("wallpaper_pan_x",0f);wallpaperPanY=prefs.getFloat("wallpaper_pan_y",0f);if(!wallpaperUriValue.isEmpty())decodeWallpaperAsync(Uri.parse(wallpaperUriValue),false);}
    private Bitmap decodeWallpaper(Uri uri){try{android.content.ContentResolver resolver=getContentResolver();BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;try(InputStream in=resolver.openInputStream(uri)){BitmapFactory.decodeStream(in,null,bounds);}int sample=1;while(Math.max(bounds.outWidth/sample,bounds.outHeight/sample)>4200)sample*=2;BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=sample;Bitmap bitmap;try(InputStream in=resolver.openInputStream(uri)){bitmap=BitmapFactory.decodeStream(in,null,opts);}if(bitmap==null)return null;int orientation=ExifInterface.ORIENTATION_NORMAL;try(InputStream in=resolver.openInputStream(uri)){orientation=new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL);}Matrix matrix=new Matrix();switch(orientation){case ExifInterface.ORIENTATION_ROTATE_90:matrix.postRotate(90);break;case ExifInterface.ORIENTATION_ROTATE_180:matrix.postRotate(180);break;case ExifInterface.ORIENTATION_ROTATE_270:matrix.postRotate(270);break;case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:matrix.setScale(-1,1);break;case ExifInterface.ORIENTATION_FLIP_VERTICAL:matrix.setScale(1,-1);break;}if(!matrix.isIdentity()){Bitmap oriented=Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),matrix,true);if(oriented!=bitmap)bitmap.recycle();bitmap=oriented;}return bitmap;}catch(Exception e){return null;}}
    private void decodeWallpaperAsync(Uri uri,boolean forEditor){wallpaperLoading=true;if(cockpit!=null)cockpit.invalidate();network.execute(()->{Bitmap decoded=decodeWallpaper(uri);runOnUiThread(()->{wallpaperLoading=false;if(decoded==null){android.widget.Toast.makeText(this,"Não foi possível abrir essa imagem",android.widget.Toast.LENGTH_SHORT).show();if(cockpit!=null)cockpit.invalidate();return;}if(cockpit!=null){cockpit.setDraftWallpaper(decoded,uri.toString(),forEditor);}});});}
    private void openWallpaperPicker(){try{Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT);pick.addCategory(Intent.CATEGORY_OPENABLE);pick.setType("image/*");pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(pick,WALLPAPER_PICK_REQUEST);}catch(Exception e){android.widget.Toast.makeText(this,"Não foi possível abrir as fotos",android.widget.Toast.LENGTH_SHORT).show();}}

    private final class Cockpit extends View{
        private final Drawable powerIcon,cloudIcon;
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);private final RectF rect=new RectF();private final Typeface orbitron,orbitronBold,rajdhani,rajdhaniBold;private final Typeface[] speedFonts=new Typeface[17];private final String[] speedFontNames={"ORBITRON","RAJDHANI","SANS","MONOSPACE","OXANIUM","CHAKRA PETCH","AUDIOWIDE","TEKO","MICHROMA","EXO 2","SAIRA","ELECTROLIZE","TEKTUR","BRUNO ACE","ALDRICH","QUANTICO","RUSSO ONE"};private final double[] demoTimes={0,1,4.5,4.72,7.4,7.62,10.3,10.52,13.1,13.32,15.9,16.12,18.7,18.92,20.8,21,24,24.5,26,28,30,31.5,32};private final double[] demoRpms={1400,3000,8600,5800,9400,6400,9600,6800,9700,7000,9800,7200,9850,7400,10000,9900,9900,8500,7600,5000,4000,1800,1400};private final double[] demoSpeeds={0,10,48,49,72,74,99,101,126,128,151,153,175,177,181,182,184,181,170,130,80,20,0};private final int[] digitFill={0xffffffff,0xffffedf0,0xffe9faff,0xffe4ffff,0xfffffbe1,0xff8effa0,0xffffedc7,0xfffff0ff,0xfff1e8ff,0xffffffff,0xffd9efff,0xff3b0811,0xffffffff,0xffffffff,0xffffeedc,0xfff0e8ff,0xffffffff,0xff29252a,0xffffffff,0xfffff3d0,0xffe4fff8};private final int[] digitGlow={0xffff1f3d,0xffff3158,0xff37bfff,0xff00eaff,0xffa5ff00,0xff20ff55,0xffffa21b,0xffff38dd,0xff9b62ff,0xffdce7ff,0xff4b9cff,0xffff183d,0xff00f0ff,0xffff325d,0xffff8733,0xff9a54ff,0xffff2f8c,0xffff2248,0xff20f5ff,0xffffc02e,0xff28ffd0};private final int[] digitOutline={0xff750013,0xff8e001e,0xff00669c,0xff007e98,0xff3b5d00,0xff005522,0xff7d3a00,0xff780050,0xff432280,0xff77869c,0xff193f85,0xffff173f,0xffff36c8,0xff87001b,0xff7d3200,0xff3c1979,0xff00609a,0xffe71942,0xff152d42,0xff8a5b00,0xff00665a};private final float[] digitBlur={13,9,14,12,12,10,11,15,12,7,11,18,14,10,11,13,15,17,13,12,12};private final int[] digitEffect={0,1,2,2,0,2,1,0,2,4,1,4,3,5,1,2,3,4,6,0,5};private final boolean[] digitAnimated={true,false,true,true,true,true,false,true,true,false,false,true,true,true,false,true,true,true,true,true,true};private final boolean[] digitRoll={false,false,false,true,false,false,false,false,true,false,false,false,true,true,false,false,true,false,false,false,true};private final String[] digitStyleNames={"REDLINE NEON","CRIMSON EDGE","ICE BLUE","LASER SWEEP","TOXIC LIME","MATRIX SCAN","AMBER RACE","PLASMA PULSE","VIOLET SCAN","GHOST WHITE","TITANIUM TRAIL","CARBON RED","HOLOGRAM","ODOMETER ROLL","NITRO ORANGE","ULTRAVIOLET","DUAL COLOR GLITCH","STEALTH OUTLINE","SPECTRUM","GOLD RUSH","MINT RACE"};private int speedFontIndex=0,speedStyleIndex=0;private String lastSpeedValue="",previousSpeedValue="";private long speedChangeAt=0;
        private float downX,downY,rpmAnimated=Float.NaN;private long lastRpmFrameAt=0,startupStartedAt=0;private boolean moved,settingsOpen=false,startupEnabled=true,wallpaperEditor=false,wallpaperDragging=false;private int settingsPage=0;private Bitmap draftWallpaper;private String draftWallpaperUri="";private float draftOpacity=.60f,draftZoom=1f,draftPanX=0f,draftPanY=0f;private float dragStartPanX,dragStartPanY;private final boolean[] demoFeatures=new boolean[3];private final Bitmap[][] featureModules=new Bitmap[3][2];private final Bitmap redBrandMark,athlonLogo,kmRacingLogo;
        Cockpit(){super(MainActivity.this);setLayerType(View.LAYER_TYPE_SOFTWARE,null);setFocusable(true);powerIcon=MainActivity.this.getDrawable(getResources().getIdentifier("power_settings_new","drawable",getPackageName())).mutate();cloudIcon=MainActivity.this.getDrawable(getResources().getIdentifier("vm_cloud","drawable",getPackageName())).mutate();startupStartedAt=SystemClock.elapsedRealtime();startupEnabled=getPreferences(MODE_PRIVATE).getBoolean("startup_animation",true);orbitron=font("orbitron_variable",Typeface.create("sans-serif",Typeface.NORMAL));orbitronBold=Typeface.create(orbitron,Typeface.BOLD);rajdhani=font("rajdhani_medium",Typeface.create("sans-serif-condensed",Typeface.NORMAL));rajdhaniBold=font("rajdhani_bold",Typeface.create("sans-serif-condensed",Typeface.BOLD));speedFonts[0]=orbitronBold;speedFonts[1]=rajdhaniBold;speedFonts[2]=Typeface.create("sans-serif",Typeface.BOLD);speedFonts[3]=Typeface.create(Typeface.MONOSPACE,Typeface.BOLD);speedFonts[4]=Typeface.create(font("oxanium_variable",orbitron),Typeface.BOLD);speedFonts[5]=font("chakra_petch_bold",rajdhaniBold);speedFonts[6]=font("audiowide_regular",orbitron);speedFonts[7]=Typeface.create(font("teko_variable",rajdhani),Typeface.BOLD);speedFonts[8]=font("michroma_regular",orbitron);speedFonts[9]=Typeface.create(font("exo2_variable",orbitron),Typeface.BOLD);speedFonts[10]=Typeface.create(font("saira_variable",rajdhani),Typeface.BOLD);speedFonts[11]=font("electrolize_regular",orbitron);speedFonts[12]=Typeface.create(font("tektur_variable",orbitron),Typeface.BOLD);speedFonts[13]=Typeface.create(font("bruno_ace_regular",orbitron),Typeface.BOLD);speedFonts[14]=Typeface.create(font("aldrich_regular",orbitron),Typeface.BOLD);speedFonts[15]=font("quantico_bold",orbitronBold);speedFonts[16]=Typeface.create(font("russo_one_regular",orbitron),Typeface.BOLD);speedFontIndex=Math.floorMod(getPreferences(MODE_PRIVATE).getInt("speed_font",0),speedFonts.length);speedStyleIndex=Math.floorMod(getPreferences(MODE_PRIVATE).getInt("speed_style",0),digitStyleNames.length);redBrandMark=featureBitmap("red_systems_logo");athlonLogo=featureBitmap("athlon_racing_official");kmRacingLogo=featureBitmap("km_racing_official");featureModules[0][0]=featureBitmap("switch_two_step_off");featureModules[0][1]=featureBitmap("switch_two_step_on");featureModules[1][0]=featureBitmap("switch_pops_and_bangs_off");featureModules[1][1]=featureBitmap("switch_pops_and_bangs_on");featureModules[2][0]=featureBitmap("switch_lenta_two_step_off");featureModules[2][1]=featureBitmap("switch_lenta_two_step_on");setContentDescription("RED Garage. Paisagem. Deslize para os lados para mudar a fonte dos números; para cima ou para baixo para mudar o estilo visual.");}
        private Bitmap featureBitmap(String name){int id=getResources().getIdentifier(name,"drawable",getPackageName());return id==0?null:BitmapFactory.decodeResource(getResources(),id);}
        void setDraftWallpaper(Bitmap bitmap,String uri,boolean forEditor){if(forEditor){draftWallpaper=bitmap;draftWallpaperUri=uri;wallpaperEditor=true;settingsPage=1;}else wallpaperBitmap=bitmap;invalidate();}
        private void beginWallpaperEdit(){draftWallpaper=wallpaperBitmap;draftWallpaperUri=wallpaperUriValue;draftOpacity=wallpaperOpacity;draftZoom=wallpaperZoom;draftPanX=wallpaperPanX;draftPanY=wallpaperPanY;wallpaperEditor=true;settingsPage=1;invalidate();}
        private void releaseWallpaperGrant(String uri){if(uri!=null&&!uri.isEmpty())try{getContentResolver().releasePersistableUriPermission(Uri.parse(uri),Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}}
        private void cancelWallpaperEdit(){if(!draftWallpaperUri.equals(wallpaperUriValue))releaseWallpaperGrant(draftWallpaperUri);draftWallpaper=wallpaperBitmap;draftWallpaperUri=wallpaperUriValue;draftOpacity=wallpaperOpacity;draftZoom=wallpaperZoom;draftPanX=wallpaperPanX;draftPanY=wallpaperPanY;wallpaperEditor=false;settingsPage=0;invalidate();}
        private void saveWallpaper(){if(draftWallpaper==null){android.widget.Toast.makeText(MainActivity.this,"Escolha uma foto primeiro",android.widget.Toast.LENGTH_SHORT).show();return;}if(!wallpaperUriValue.equals(draftWallpaperUri))releaseWallpaperGrant(wallpaperUriValue);wallpaperBitmap=draftWallpaper;wallpaperUriValue=draftWallpaperUri;wallpaperOpacity=draftOpacity;wallpaperZoom=draftZoom;wallpaperPanX=draftPanX;wallpaperPanY=draftPanY;android.content.SharedPreferences.Editor edit=getPreferences(MODE_PRIVATE).edit().putString("wallpaper_uri",wallpaperUriValue).putFloat("wallpaper_opacity",wallpaperOpacity).putFloat("wallpaper_zoom",wallpaperZoom).putFloat("wallpaper_pan_x",wallpaperPanX).putFloat("wallpaper_pan_y",wallpaperPanY);edit.apply();wallpaperEditor=false;settingsPage=0;settingsOpen=false;invalidate();}
        private void removeWallpaper(){releaseWallpaperGrant(wallpaperUriValue);if(!draftWallpaperUri.equals(wallpaperUriValue))releaseWallpaperGrant(draftWallpaperUri);wallpaperBitmap=null;draftWallpaper=null;wallpaperUriValue="";draftWallpaperUri="";android.content.SharedPreferences.Editor edit=getPreferences(MODE_PRIVATE).edit();edit.remove("wallpaper_uri").remove("wallpaper_opacity").remove("wallpaper_zoom").remove("wallpaper_pan_x").remove("wallpaper_pan_y").apply();wallpaperEditor=false;settingsPage=0;settingsOpen=false;invalidate();}
        private Typeface font(String name,Typeface fallback){try{int id=getResources().getIdentifier(name,"font",getPackageName());return id==0?fallback:getResources().getFont(id);}catch(Exception e){return fallback;}}
        private void style(int color,float width,Paint.Style type){p.setShader(null);p.clearShadowLayer();p.setAlpha(255);p.setColor(color);p.setStrokeWidth(width);p.setStyle(type);p.setStrokeCap(Paint.Cap.BUTT);}
        private void txt(Canvas c,String value,float x,float y,float size,int color,Typeface face,Paint.Align align){style(color,1,Paint.Style.FILL);p.setTextSize(size);p.setTypeface(face);p.setTextAlign(align);c.drawText(value,x,y,p);}
        private void fitTxt(Canvas c,String value,float x,float y,float size,float maxWidth,int color,Typeface face,Paint.Align align){style(color,1,Paint.Style.FILL);p.setTextSize(size);p.setTypeface(face);p.setTextAlign(align);float width=Math.max(1,p.measureText(value)),sx=Math.min(1f,maxWidth/width);c.save();c.translate(x,y);c.scale(sx,1);c.drawText(value,0,0,p);c.restore();}
        private void glowText(Canvas c,String v,float x,float y,float size,int color,Typeface face,Paint.Align align,float blur){style(color,1,Paint.Style.FILL);p.setTypeface(face);p.setTextSize(size);p.setTextAlign(align);p.setShadowLayer(blur,0,0,color);c.drawText(v,x,y,p);p.clearShadowLayer();}
        private int activeDigitGlow(long now){if(speedStyleIndex==18){float hue=(now%4200L)*360f/4200f;return Color.HSVToColor(new float[]{hue,.92f,1f});}return digitGlow[speedStyleIndex];}
        private void drawStyledDigit(Canvas c,String glyph,float x,float y,float size,Typeface face,long now){int fill=digitFill[speedStyleIndex],glow=activeDigitGlow(now),outline=digitOutline[speedStyleIndex],effect=digitEffect[speedStyleIndex];float cell=58f;style(fill,1,Paint.Style.FILL);p.setTypeface(face);p.setTextSize(size);p.setTextAlign(Paint.Align.CENTER);float width=Math.max(1,p.measureText(glyph)),sx=Math.min(1.16f,48f/width);float pulse=digitAnimated[speedStyleIndex]?.64f+.36f*(.5f+.5f*(float)Math.sin(now/280.0)):1f;c.save();c.translate(x,y);c.scale(sx,1);
            if(effect==1||effect==3){int echo=effect==3?Color.HSVToColor(new float[]{(now/7L%360),.95f,1f}):glow;style(echo,1,Paint.Style.FILL);p.setTypeface(face);p.setTextSize(size);p.setTextAlign(Paint.Align.CENTER);p.setAlpha(105);float jitter=effect==3?(float)Math.sin(now/37.0)*1.3f:0;c.drawText(glyph,-1.6f+jitter,-.6f,p);c.drawText(glyph,1.6f-jitter,.6f,p);}
            if(effect==5){style(glow,Math.max(3f,size*.09f),Paint.Style.STROKE);p.setTypeface(face);p.setTextSize(size);p.setTextAlign(Paint.Align.CENTER);p.setAlpha(95);c.drawText(glyph,-1,0,p);p.setAlpha(255);}
            style(outline,Math.max(2f,size*.055f),Paint.Style.STROKE);p.setTypeface(face);p.setTextSize(size);p.setTextAlign(Paint.Align.CENTER);p.setShadowLayer(digitBlur[speedStyleIndex]*pulse,0,0,glow);c.drawText(glyph,0,0,p);p.clearShadowLayer();
            style(fill,1,Paint.Style.FILL);p.setTypeface(face);p.setTextSize(size);p.setTextAlign(Paint.Align.CENTER);if(effect==2){float sweep=(now%1450L)*90f/1450f-45f;p.setShader(new LinearGradient(sweep-18,-size,sweep+18,size,new int[]{outline,fill,glow,fill,outline},null,Shader.TileMode.CLAMP));}p.setShadowLayer(digitBlur[speedStyleIndex]*(effect==4?.9f:.55f)*pulse,0,0,glow);c.drawText(glyph,0,0,p);p.clearShadowLayer();p.setShader(null);c.restore();}
        private void fixedDigitSpeed(Canvas c,String value,float center,float baseline,float size,Typeface face){long now=SystemClock.elapsedRealtime();if(!value.equals(lastSpeedValue)){previousSpeedValue=lastSpeedValue.isEmpty()?value:lastSpeedValue;lastSpeedValue=value;speedChangeAt=now;}float cell=58f,left=center-cell*(value.length()-1)/2f,rollProgress=Math.min(1,(now-speedChangeAt)/150f);boolean rolling=digitRoll[speedStyleIndex]&&previousSpeedValue.length()==value.length()&&rollProgress<1;if(digitAnimated[speedStyleIndex]||rolling)postInvalidateDelayed(80);for(int i=0;i<value.length();i++){String glyph=value.substring(i,i+1),old=previousSpeedValue.length()==value.length()?previousSpeedValue.substring(i,i+1):glyph;float x=left+i*cell;if(rolling&&!old.equals(glyph)){c.save();c.clipRect(x-cell*.48f,baseline-size-2,x+cell*.48f,baseline+size*.25f);drawStyledDigit(c,old,x,baseline-rollProgress*size,size,face,now);drawStyledDigit(c,glyph,x,baseline+(1-rollProgress)*size,size,face,now);c.restore();}else drawStyledDigit(c,glyph,x,baseline,size,face,now);}}
        private void fixedRpmReadout(Canvas c,float rpm,boolean available,float center,float baseline,int color){int thousands=(int)rpm/1000;String digits=available?(thousands<10?" "+thousands:Integer.toString(thousands))+String.format(Locale.ROOT,".%03d",(int)rpm%1000):"--.---";float size=13,cell=9.4f,gap=4f;Typeface display=speedFonts[speedFontIndex];style(color,1,Paint.Style.FILL);p.setTypeface(display);p.setTextSize(size);p.setTextAlign(Paint.Align.CENTER);float suffixWidth=p.measureText("RPM"),total=cell*digits.length()+gap+suffixWidth,left=center-total/2f;for(int i=0;i<digits.length();i++){String glyph=digits.substring(i,i+1);float glyphWidth=Math.max(1,p.measureText(glyph)),sx=Math.min(1.16f,(cell*.86f)/glyphWidth);c.save();c.translate(left+cell*(i+.5f),baseline);c.scale(sx,1);p.setShadowLayer(3f,0f,0f,color);c.drawText(glyph,0,0,p);p.clearShadowLayer();c.restore();}txt(c,"RPM",left+cell*digits.length()+gap,baseline,size,color,display,Paint.Align.LEFT);}
        private float smoothRpm(float target){long now=SystemClock.elapsedRealtime();if(!Float.isFinite(rpmAnimated)){rpmAnimated=target;}else{float dt=Math.min(33,Math.max(1,now-lastRpmFrameAt))/1000f;float tau=target>=rpmAnimated?.12f:.16f;float alpha=1f-(float)Math.exp(-dt/tau);rpmAnimated+=(target-rpmAnimated)*alpha;if(Math.abs(target-rpmAnimated)<3f)rpmAnimated=target;}lastRpmFrameAt=now;if(Math.abs(target-rpmAnimated)>3f)postInvalidateOnAnimation();return rpmAnimated;}
        private void replayStartupCheck(){if(startupEnabled)startupStartedAt=SystemClock.elapsedRealtime();invalidate();}
        private float startupPhase(long elapsed,float peak){if(elapsed<=1500){float t=Math.max(0,Math.min(1,elapsed/1500f));return peak*t*t*(3f-2f*t);}float t=Math.max(0,Math.min(1,(elapsed-1500)/1500f));return peak*(1f-t*t*(3f-2f*t));}
        private float startupSpeed(long elapsed){return startupPhase(elapsed,999f);}
        private float startupRpm(long elapsed){return startupPhase(elapsed,APP_RPM_MAX);}
        private void card(Canvas c,float x,float y,float w,float h){rect.set(x,y,x+w,y+h);style(BG,1,Paint.Style.FILL);p.setShader(new LinearGradient(x,y,x+w,y+h,new int[]{CARD,0xff0a0a0d},null,Shader.TileMode.CLAMP));c.drawRoundRect(rect,10,10,p);p.setShader(null);style(BORDER,1,Paint.Style.STROKE);c.drawRoundRect(rect,10,10,p);}

        private boolean localFresh(){return BridgeService.telemetryFresh();}
        private boolean telemetryFresh(){return demoMode||localFresh();}
        private double localValue(String key){return BridgeService.localTelemetryValue(key);}
        private double demoTime(){return Math.max(0,SystemClock.elapsedRealtime()-demoStartedAt)/1000.0%32.0;}
        private double demoTrack(double t,double[] values){for(int i=1;i<demoTimes.length;i++)if(t<=demoTimes[i]){double f=(t-demoTimes[i-1])/(demoTimes[i]-demoTimes[i-1]);return values[i-1]+(values[i]-values[i-1])*Math.max(0,Math.min(1,f));}return values[values.length-1];}
        private boolean demoShift(double t){for(double shift:new double[]{4.5,7.4,10.3,13.1,15.9,18.7})if(t>=shift&&t<shift+.24)return true;return false;}
        private String demoDrivingState(){double t=demoTime();if(t>=21&&t<24)return "DEMO · CORTE 10.000 RPM";if(t>=24)return t>=31.5?"DEMO · PARADA": "DEMO · DESACELERANDO";if(demoShift(t))return "DEMO · TROCA DE MARCHA";return t<1?"DEMO · SAÍDA": "DEMO · ACELERANDO";}
        private double demoValue(String key){double t=demoTime(),rpm=demoTrack(t,demoRpms);if(t>=21&&t<24)rpm=10000;rpm=Math.min(10000,rpm);boolean shifting=demoShift(t);double throttle=t>=24?Math.max(3,35*(1-(t-24)/8)):shifting?24:94;return switch(key){case "rpm"->rpm;case "engine_c"->82+4*Math.sin(t*.18);case "battery_v"->14.0+.16*Math.sin(t*.7);case "tps_pct"->throttle;case "air_c"->27+1.3*Math.sin(t*.24);case "injection_ms"->.8+throttle*.045+rpm/10000*1.25;case "ignition_deg"->27-rpm/10000*8;default->Double.NaN;};}
        private float displaySpeed(){if(!demoMode)return filtered;return (float)demoTrack(demoTime(),demoSpeeds);}
        private double value(String key){return demoMode?demoValue(key):localValue(key);}

        private boolean bridgeConnected(){return BridgeService.ready;}
        @Override protected void onDraw(Canvas raw){super.onDraw(raw);float scaleX=getWidth()/844f,scaleY=getHeight()/390f;raw.save();raw.scale(scaleX,scaleY);Canvas c=raw;
            c.drawColor(BG);p.setShader(new RadialGradient(422,191,470,new int[]{0xff2c0711,0xff12070b,BG},null,Shader.TileMode.CLAMP));c.drawRect(0,0,844,390,p);p.setShader(null);if(wallpaperBitmap!=null)drawCover(c,wallpaperBitmap,new RectF(0,0,844,390),wallpaperOpacity,wallpaperZoom,wallpaperPanX,wallpaperPanY);
            header(c);leftCards(c);rightCards(c);drawSessionMetrics(c);drawPartnerLogos(c);gauge(c);if(overlay==0)drawFeatureToggles(c);
            if(overlay!=0)drawOverlay(c);else if(settingsOpen){if(settingsPage==1)drawWallpaperEditor(c);else if(settingsPage==2)drawThemePopup(c);else{drawSettingsPopup(c);settingsThemeShortcut(c);}}c.restore();
        }
        private void header(Canvas c){if(redBrandMark!=null){rect.set(23,5,61,43);style(Color.WHITE,1,Paint.Style.FILL);p.setFilterBitmap(true);c.drawBitmap(redBrandMark,null,rect,p);p.setFilterBitmap(false);}txt(c,"GARAGE",72,29,15,WHITE,orbitronBold,Paint.Align.LEFT);txt(c,new SimpleDateFormat("HH:mm",Locale.getDefault()).format(new Date()),422,28,15,LABEL,orbitron,Paint.Align.CENTER);drawCloudStatus(c);drawSettingsGear(c);drawTopPowerButton(c);}
        private void drawCloudStatus(Canvas c){boolean online=BridgeService.cloudOnline&&BridgeService.cloudLastResponseAt>0&&SystemClock.elapsedRealtime()-BridgeService.cloudLastResponseAt<10000;cloudIcon.setTint(online?0xff32d74b:0xffff3b30);cloudIcon.setBounds(714,15,730,31);cloudIcon.draw(c);}
        private void drawSettingsGear(Canvas c){rect.set(746,9,778,41);style(0xff10080c,1,Paint.Style.FILL);c.drawRoundRect(rect,7,7,p);style(BORDER,1,Paint.Style.STROKE);c.drawRoundRect(rect,7,7,p);float cx=762,cy=25;int color=settingsOpen?WHITE:RED_TEXT;for(int i=0;i<8;i++){c.save();c.rotate(i*45,cx,cy);rect.set(cx-1.45f,cy-9.5f,cx+1.45f,cy-5.2f);style(color,1,Paint.Style.FILL);c.drawRoundRect(rect,1,1,p);c.restore();}style(color,1.5f,Paint.Style.STROKE);c.drawCircle(cx,cy,5.9f,p);style(BG,1,Paint.Style.FILL);c.drawCircle(cx,cy,2f,p);}
        private void drawTopPowerButton(Canvas c){rect.set(792,9,824,41);style(0xff10080c,1,Paint.Style.FILL);c.drawRoundRect(rect,9,9,p);style(BORDER,1,Paint.Style.STROKE);c.drawRoundRect(rect,9,9,p);powerIcon.setTint(RED_TEXT);powerIcon.setBounds(796,13,820,37);powerIcon.draw(c);}
        private void settingsThemeShortcut(Canvas c){settingsButton(c,519,43,"TEMAS");}
        private void drawThemePopup(Canvas c){
            style(0xb8000000,1,Paint.Style.FILL);c.drawRect(0,0,844,390,p);
            rect.set(240,35,604,355);style(0xff10080c,1,Paint.Style.FILL);c.drawRoundRect(rect,12,12,p);style(BORDER,1,Paint.Style.STROKE);c.drawRoundRect(rect,12,12,p);
            txt(c,"TEMAS DO GARAGE",422,60,13,WHITE,orbitronBold,Paint.Align.CENTER);style(BORDER,1,Paint.Style.STROKE);c.drawLine(260,72,584,72,p);
            txt(c,"COR DA INTERFACE",270,96,10,WHITE,rajdhaniBold,Paint.Align.LEFT);txt(c,"BORDAS E DESTAQUES",270,108,7,LABEL,rajdhaniBold,Paint.Align.LEFT);
            for(int i=0;i<UI_THEME_NAMES.length;i++){float x=269+i*62;int color=UI_THEMES[i][1];rect.set(x,117,x+50,143);style(color,1,Paint.Style.FILL);c.drawRoundRect(rect,6,6,p);style(i==uiThemeIndex?WHITE:color,i==uiThemeIndex?2:1,Paint.Style.STROKE);c.drawRoundRect(rect,6,6,p);txt(c,UI_THEME_NAMES[i],x+25,155,6.5f,i==uiThemeIndex?WHITE:LABEL,rajdhaniBold,Paint.Align.CENTER);}
            style(BORDER,1,Paint.Style.STROKE);c.drawLine(260,167,584,167,p);txt(c,"RPM + SHIFT LIGHTS",270,190,10,WHITE,rajdhaniBold,Paint.Align.LEFT);txt(c,"ALERTA DE TROCA PISCA VERMELHO",270,202,7,LABEL,rajdhaniBold,Paint.Align.LEFT);
            drawThemeChoice(c,270,214,145,48,"COMPETIÇÃO","BRANCO · ÂMBAR · VERMELHO",RpmPalette.colorMode()==0);
            drawThemeChoice(c,429,214,145,48,"REDLINE","TONS DE VERMELHO",RpmPalette.colorMode()==1);
            int[] preview={RpmPalette.colorFor(4000),RpmPalette.colorFor(7000),RpmPalette.colorFor(8200),RpmPalette.colorFor(9000),RpmPalette.alertColor()};
            for(int i=0;i<preview.length;i++){rect.set(270+i*24,279,288+i*24,287);style(preview[i],1,Paint.Style.FILL);c.drawRoundRect(rect,2,2,p);}
            txt(c,"RPM E BARRA COMBINAM · PISCADA FINAL SEMPRE VERMELHA",422,303,6.5f,LABEL,rajdhaniBold,Paint.Align.CENTER);
            style(BORDER,1,Paint.Style.STROKE);c.drawLine(260,314,584,314,p);txt(c,"VOLTAR",300,337,8,RED_TEXT,rajdhaniBold,Paint.Align.CENTER);txt(c,"FECHAR",566,337,8,RED_TEXT,rajdhaniBold,Paint.Align.CENTER);
        }
        private void drawThemeChoice(Canvas c,float x,float y,float w,float h,String title,String detail,boolean selected){rect.set(x,y,x+w,y+h);style(selected?0xff25131a:0xff140c11,1,Paint.Style.FILL);c.drawRoundRect(rect,6,6,p);style(selected?NEON:BORDER,selected?1.5f:1f,Paint.Style.STROKE);c.drawRoundRect(rect,6,6,p);txt(c,title,x+w/2,y+18,8,selected?WHITE:LABEL,rajdhaniBold,Paint.Align.CENTER);fitTxt(c,detail,x+w/2,y+34,5.5f,w-10,LABEL,rajdhaniBold,Paint.Align.CENTER);}
        private void drawSettingsSwitch(Canvas c,float x,float y,boolean enabled){int color=enabled?0xff32d74b:NEON;rect.set(x,y,x+46,y+18);style(enabled?0xff124521:0xff300912,1,Paint.Style.FILL);c.drawRoundRect(rect,9,9,p);style(color,1,Paint.Style.STROKE);c.drawRoundRect(rect,9,9,p);style(color,1,Paint.Style.FILL);p.setShadowLayer(4,0,0,color);c.drawCircle(enabled?x+36:x+10,y+9,5,p);p.clearShadowLayer();}
        private void drawCover(Canvas c,Bitmap bitmap,RectF box,float opacity,float zoom,float panX,float panY){if(bitmap==null)return;float scale=Math.max(box.width()/bitmap.getWidth(),box.height()/bitmap.getHeight())*Math.max(1f,zoom),w=bitmap.getWidth()*scale,h=bitmap.getHeight()*scale,overflowX=Math.max(0,w-box.width()),overflowY=Math.max(0,h-box.height()),left=box.left+(box.width()-w)/2f+panX*overflowX/2f,top=box.top+(box.height()-h)/2f+panY*overflowY/2f;int save=c.save();c.clipRect(box);style(Color.WHITE,1,Paint.Style.FILL);p.setAlpha(Math.max(0,Math.min(255,Math.round(opacity*255))));p.setFilterBitmap(true);c.drawBitmap(bitmap,null,new RectF(left,top,left+w,top+h),p);p.setAlpha(255);p.setFilterBitmap(false);c.restoreToCount(save);}
        private void drawSettingsPopup(Canvas c){style(0xb8000000,1,Paint.Style.FILL);c.drawRect(0,0,844,390,p);rect.set(240,35,604,355);style(0xff10080c,1,Paint.Style.FILL);c.drawRoundRect(rect,12,12,p);style(BORDER,1,Paint.Style.STROKE);c.drawRoundRect(rect,12,12,p);txt(c,"AJUSTES",422,60,14,WHITE,orbitronBold,Paint.Align.CENTER);style(BORDER,1,Paint.Style.STROKE);c.drawLine(260,72,584,72,p);txt(c,"MODO DEMO",270,95,11,WHITE,rajdhaniBold,Paint.Align.LEFT);txt(c,"DADOS SIMULADOS · SEM COMANDO ECU",270,108,7,LABEL,rajdhaniBold,Paint.Align.LEFT);drawSettingsSwitch(c,519,81,demoMode);style(BORDER,1,Paint.Style.STROKE);c.drawLine(260,120,584,120,p);txt(c,"ANIMAÇÃO INICIAL",270,143,11,WHITE,rajdhaniBold,Paint.Align.LEFT);txt(c,"AUTOCHECAGEM DE 3 SEGUNDOS",270,156,7,LABEL,rajdhaniBold,Paint.Align.LEFT);drawSettingsSwitch(c,519,130,startupEnabled);style(BORDER,1,Paint.Style.STROKE);c.drawLine(260,169,584,169,p);txt(c,"BRILHO MÁXIMO AUTOMÁTICO",270,192,10,WHITE,rajdhaniBold,Paint.Align.LEFT);txt(c,"ATIVADO: MÁXIMO · DESATIVADO: SEGUE O SISTEMA",270,205,6,LABEL,rajdhaniBold,Paint.Align.LEFT);drawSettingsSwitch(c,519,179,maxBrightnessOnStartup);style(BORDER,1,Paint.Style.STROKE);c.drawLine(260,218,584,218,p);txt(c,"FOTO DE CAPA",270,241,11,WHITE,rajdhaniBold,Paint.Align.LEFT);txt(c,wallpaperBitmap==null?"ESCOLHER E AJUSTAR UMA FOTO":"CAPA SALVA · TOQUE PARA EDITAR",270,254,7,LABEL,rajdhaniBold,Paint.Align.LEFT);settingsButton(c,519,225,wallpaperBitmap==null?"ESCOLHER":"EDITAR");rect.set(270,259,584,271);style(0xff16080d,1,Paint.Style.FILL);c.drawRoundRect(rect,4,4,p);style(0xff6b1826,1,Paint.Style.STROKE);c.drawRoundRect(rect,4,4,p);txt(c,"TOP SPEED DA MOTO",277,268,6.5f,LABEL,rajdhaniBold,Paint.Align.LEFT);txt(c,String.format(Locale.ROOT,"%.0f KM/H",allTimeGpsTopSpeedKmh),577,268,8,NEON,rajdhaniBold,Paint.Align.RIGHT);style(BORDER,1,Paint.Style.STROKE);c.drawLine(260,274,584,274,p);txt(c,"PACOTES DO PAINEL",270,291,10,WHITE,rajdhaniBold,Paint.Align.LEFT);fitTxt(c,otaUiStatus,270,307,6,235,LABEL,rajdhaniBold,Paint.Align.LEFT);settingsButton(c,519,278,"SINCRONIZAR");style(BORDER,1,Paint.Style.STROKE);c.drawLine(260,314,584,314,p);txt(c,"VERSÃO "+appVersionName+" · "+RpmPalette.status(),270,337,6.5f,LABEL,rajdhaniBold,Paint.Align.LEFT);txt(c,"DESENVOLVIDO POR @redronald",422,337,7,LABEL,rajdhaniBold,Paint.Align.CENTER);txt(c,"FECHAR",566,337,8,RED_TEXT,rajdhaniBold,Paint.Align.CENTER);}
        private void settingsButton(Canvas c,float x,float y,String text){rect.set(x,y,x+60,y+23);style(0xff260912,1,Paint.Style.FILL);c.drawRoundRect(rect,5,5,p);style(NEON,1,Paint.Style.STROKE);c.drawRoundRect(rect,5,5,p);txt(c,text,x+30,y+15,7,WHITE,rajdhaniBold,Paint.Align.CENTER);}
        private void slider(Canvas c,float x1,float x2,float y,float value){rect.set(x1,y-2,x2,y+2);style(OFF,1,Paint.Style.FILL);c.drawRoundRect(rect,3,3,p);rect.set(x1,y-2,x1+(x2-x1)*Math.max(0,Math.min(1,value)),y+2);style(NEON,1,Paint.Style.FILL);c.drawRoundRect(rect,3,3,p);style(WHITE,1,Paint.Style.FILL);p.setShadowLayer(3,0,0,NEON);c.drawCircle(x1+(x2-x1)*Math.max(0,Math.min(1,value)),y,5,p);p.clearShadowLayer();}
        private void drawWallpaperEditor(Canvas c){style(0xd5000000,1,Paint.Style.FILL);c.drawRect(0,0,844,390,p);rect.set(100,20,744,370);style(0xff10080c,1,Paint.Style.FILL);c.drawRoundRect(rect,12,12,p);style(BORDER,1,Paint.Style.STROKE);c.drawRoundRect(rect,12,12,p);txt(c,"FOTO DE CAPA",422,44,13,WHITE,orbitronBold,Paint.Align.CENTER);RectF preview=new RectF(220,56,624,243);rect.set(preview);style(BG,1,Paint.Style.FILL);c.drawRoundRect(rect,5,5,p);p.setShader(new RadialGradient(422,150,270,new int[]{0xff2c0711,0xff12070b,BG},null,Shader.TileMode.CLAMP));c.drawRoundRect(rect,5,5,p);p.setShader(null);drawCover(c,draftWallpaper,preview,draftOpacity,draftZoom,draftPanX,draftPanY);int sv=c.save();c.clipRect(preview);rect.set(229,67,278,115);style(0xcc10080c,1,Paint.Style.FILL);c.drawRoundRect(rect,4,4,p);rect.set(566,67,615,115);c.drawRoundRect(rect,4,4,p);rect.set(229,121,278,170);c.drawRoundRect(rect,4,4,p);rect.set(566,121,615,170);c.drawRoundRect(rect,4,4,p);style(0x99ff1f3d,2,Paint.Style.STROKE);c.drawCircle(422,149,58,p);c.drawCircle(422,149,51,p);txt(c,"RED GARAGE",422,148,12,WHITE,orbitronBold,Paint.Align.CENTER);txt(c,"000",422,178,16,WHITE,orbitronBold,Paint.Align.CENTER);txt(c,"KM/H",422,190,6,RED_TEXT,rajdhaniBold,Paint.Align.CENTER);c.restoreToCount(sv);style(BORDER,1,Paint.Style.STROKE);c.drawRoundRect(preview,5,5,p);txt(c,wallpaperLoading?"CARREGANDO FOTO…":draftWallpaper==null?"TOQUE EM ESCOLHER FOTO":"ARRASTE A FOTO PARA AJUSTAR A POSIÇÃO",422,253,7,LABEL,rajdhaniBold,Paint.Align.CENTER);txt(c,"ZOOM",220,271,8,WHITE,rajdhaniBold,Paint.Align.LEFT);txt(c,String.format(Locale.ROOT,"%.0f%%",draftZoom*100),624,271,8,LABEL,rajdhaniBold,Paint.Align.RIGHT);slider(c,300,624,267,(draftZoom-1f)/1f);txt(c,"OPACIDADE",220,294,8,WHITE,rajdhaniBold,Paint.Align.LEFT);txt(c,String.format(Locale.ROOT,"%.0f%%",draftOpacity*100),624,294,8,LABEL,rajdhaniBold,Paint.Align.RIGHT);slider(c,300,624,290,draftOpacity);settingsButton(c,220,317,"ESCOLHER");settingsButton(c,328,317,"REMOVER");settingsButton(c,436,317,"CANCELAR");settingsButton(c,544,317,"SALVAR");}
        private void drawMark(Canvas c,float x,float y){c.save();c.translate(x,y);Path a=new Path();a.moveTo(0,16);a.lineTo(9,0);a.lineTo(18,16);a.lineTo(13,16);a.lineTo(9,9);a.lineTo(5,16);a.close();style(NEON,1,Paint.Style.FILL);p.setShadowLayer(6,0,0,NEON);c.drawPath(a,p);p.clearShadowLayer();c.restore();}
        private void label(Canvas c,String text,float x,float y){fitTxt(c,text,x,y,11,176,LABEL,speedFonts[speedFontIndex],Paint.Align.LEFT);}
        private String metric(String key,int digits){double n=value(key);return Double.isFinite(n)?fmt((float)n):"—";}
        private void valueText(Canvas c,String text,float x,float y,float size){glowText(c,text,x,y,size,WHITE,speedFonts[speedFontIndex],Paint.Align.LEFT,2.2f);}
        private void bar(Canvas c,float x,float y,float width,double amount,double max){rect.set(x,y,x+width,y+4);style(OFF,1,Paint.Style.FILL);c.drawRoundRect(rect,2,2,p);if(Double.isFinite(amount)&&amount>=0&&max>0){rect.set(x,y,x+(float)(width*Math.min(1,amount/max)),y+4);style(NEON,1,Paint.Style.FILL);p.setShadowLayer(5,0,0,NEON);c.drawRoundRect(rect,2,2,p);p.clearShadowLayer();}}
        private void valueCard(Canvas c,String title,String value,String unit,float x,float y,int height,boolean hasBar,double amount,double max){card(c,x,y,200,height);label(c,title,x+12,y+16);String shown=value;float size=19;if(shown.length()>8)size=15;valueText(c,shown,x+12,y+(hasBar?43:38),size);if(!unit.isEmpty())txt(c,unit,x+72,y+(hasBar?43:38),11,RED_TEXT,speedFonts[speedFontIndex],Paint.Align.LEFT);if(hasBar)bar(c,x+12,y+height-11,176,amount,max);}
        private void leftCards(Canvas c){double temp=value("engine_c"),battery=value("battery_v"),tps=value("tps_pct");valueCard(c,"TEMP. MOTOR",Double.isFinite(temp)?String.format(Locale.ROOT,"%.0f",temp):"—","°C",22,57,62,true,temp,120);
            valueCard(c,"BATERIA",Double.isFinite(battery)?fmt((float)battery):"—","V",22,126,52,false,Double.NaN,1);
            valueCard(c,"TPS",Double.isFinite(tps)?String.format(Locale.ROOT,"%.0f",tps):"—","%",22,184,52,false,Double.NaN,1);
            card(c,22,254,200,74);label(c,"TRIP A",34,271);String trip=demoMode?fmt((float)(1.2+(SystemClock.elapsedRealtime()-demoStartedAt)/60000.0*.38)):fmt((float)(distanceMeters/1000));valueText(c,trip,34,300,19);txt(c,"KM",88,300,11,RED_TEXT,speedFonts[speedFontIndex],Paint.Align.LEFT);fitTxt(c,demoMode?"DEMO · NÃO SALVA":tracking?"● GRAVANDO · TOQUE PARA PARAR":"TOQUE INICIA · SEGURE HISTÓRICO",34,319,8,176,demoMode?0xff8fffa1:tracking?NEON:LABEL,speedFonts[speedFontIndex],Paint.Align.LEFT);
        }
        private void drawPartnerLogos(Canvas c){if(athlonLogo==null||kmRacingLogo==null)return;float h=18f,athlonW=h*athlonLogo.getWidth()/athlonLogo.getHeight(),kmW=h*kmRacingLogo.getWidth()/kmRacingLogo.getHeight(),gap=18f,total=athlonW+gap+kmW,x=122-total/2f,y=369f;style(Color.WHITE,1,Paint.Style.FILL);p.setFilterBitmap(true);rect.set(x,y,x+athlonW,y+h);c.drawBitmap(athlonLogo,null,rect,p);x+=athlonW+gap;rect.set(x,y,x+kmW,y+h);c.drawBitmap(kmRacingLogo,null,rect,p);p.setFilterBitmap(false);}
        private void sessionMetricCard(Canvas c,float x,String title,String value,String unit){
            float y=339f,w=96f,h=22f;rect.set(x,y,x+w,y+h);style(0xff10070b,1,Paint.Style.FILL);c.drawRoundRect(rect,5f,5f,p);
            style(0xff7d1a30,1f,Paint.Style.STROKE);c.drawRoundRect(rect,5f,5f,p);
            fitTxt(c,title,x+5f,y+8f,6.5f,86f,0xffff657b,rajdhaniBold,Paint.Align.LEFT);
            style(NEON,1,Paint.Style.FILL);p.setTextSize(10f);p.setTypeface(rajdhaniBold);p.setTextAlign(Paint.Align.LEFT);p.setShadowLayer(4f,0f,0f,NEON);c.drawText(value,x+6f,y+19f,p);p.clearShadowLayer();
            txt(c,unit,x+w-5f,y+18f,6f,LABEL,rajdhaniBold,Paint.Align.RIGHT);
        }
        private void drawSessionMetrics(Canvas c){float top=demoMode?demoSessionTopSpeedKmh:sessionTopSpeedKmh;double distance=demoMode?demoSessionDistanceMeters:sessionDistanceMeters;String distanceText=demoMode?fmtDemoDistance((float)(distance/1000d)):fmt((float)(distance/1000d));sessionMetricCard(c,22f,"TOP SPEED DA SESSÃO",String.format(Locale.ROOT,"%.0f",top),"KM/H");sessionMetricCard(c,126f,"DISTÂNCIA PERCORRIDA",distanceText,"KM");}
        private void rightCards(Canvas c){boolean fresh=telemetryFresh(),connected=bridgeConnected();card(c,622,57,200,52);label(c,"ATHLON · BLUETOOTH",634,73);String status=demoMode?"MODO DEMO":connectionLabel(connected,fresh);int statusSize=status.length()>13?10:status.length()>10?12:14;glowText(c,"◆",636,97,15,connected?NEON:0xff6a2935,rajdhaniBold,Paint.Align.LEFT,connected?5:0);fitTxt(c,status,657,96,statusSize,153,demoMode?0xff8fffa1:connected&&fresh?WHITE:RED_TEXT,speedFonts[speedFontIndex],Paint.Align.LEFT);
            boolean gpsFresh=demoMode||lastFixAt>0&&System.currentTimeMillis()-lastFixAt<3000;card(c,622,116,200,72);label(c,"GPS · POSIÇÃO / VELOCIDADE",634,132);signalBars(c,635,141);String sats=demoMode?"12/12 SAT":gpsVisibleSatellites>0?gpsSatellites+"/"+gpsVisibleSatellites+" SAT":gpsFresh?"FIX GPS":"BUSCANDO";fitTxt(c,sats,663,151,7,48,WHITE,speedFonts[speedFontIndex],Paint.Align.LEFT);String pos=demoMode?"DEMO":gpsFresh&&Float.isFinite(positionAccuracy)?"POS. ±"+fmt(positionAccuracy)+" M":"POS. —";fitTxt(c,pos,713,151,8,93,demoMode?0xff8fffa1:LABEL,speedFonts[speedFontIndex],Paint.Align.LEFT);
            style(BORDER,1,Paint.Style.STROKE);c.drawLine(634,158,810,158,p);c.drawLine(721,163,721,183,p);txt(c,"INTERVALO",634,169,6,LABEL,rajdhaniBold,Paint.Align.LEFT);txt(c,"FREQUÊNCIA",730,169,6,LABEL,rajdhaniBold,Paint.Align.LEFT);boolean cadenceFresh=demoMode||lastGpsCallbackElapsed>0&&SystemClock.elapsedRealtime()-lastGpsCallbackElapsed<3000&&Float.isFinite(gpsIntervalAverageMs);String interval=demoMode?"200 ms":cadenceFresh?Math.round(gpsIntervalAverageMs)+" ms":"— ms";String rate=demoMode?"5,0 Hz":cadenceFresh?fmt(1000f/gpsIntervalAverageMs)+" Hz":"— Hz";fitTxt(c,interval,634,182,9,80,WHITE,speedFonts[speedFontIndex],Paint.Align.LEFT);fitTxt(c,rate,730,182,9,80,WHITE,speedFonts[speedFontIndex],Paint.Align.LEFT);
            double air=value("air_c"),injection=value("injection_ms"),ignition=value("ignition_deg");valueCard(c,"TEMP. AR",Double.isFinite(air)?String.format(Locale.ROOT,"%.0f",air):"—","°C",622,195,52,false,Double.NaN,1);
            valueCard(c,"INJEÇÃO",Double.isFinite(injection)?fmt((float)injection):"—","MS",622,254,52,false,Double.NaN,1);
            valueCard(c,"AVANÇO ECU",Double.isFinite(ignition)?fmt((float)ignition):"—","°",622,313,52,false,Double.NaN,1);
        }
        private String connectionLabel(boolean connected,boolean fresh){
            if(connected)return fresh?"CONECTADO":"SEM TELEMETRIA";
            String state=BridgeService.status==null?"":BridgeService.status.toLowerCase(Locale.ROOT);
            if(state.contains("permissão bluetooth"))return "PERMITA BLUETOOTH";
            if(state.contains("bluetooth desligado")||state.contains("ative o bluetooth"))return "LIGAR BLUETOOTH";
            if(state.contains("buscando")||state.contains("procurando"))return "BUSCANDO ATHLON";
            if(state.contains("conectando"))return "CONECTANDO";
            if(state.contains("permissão")||state.contains("denied"))return "PERMISSÃO BT";
            if(BridgeService.running)return "INICIALIZANDO";
            return "TOQUE PARA BUSCAR";
        }
        private void signalBars(Canvas c,float x,float y){boolean hasFix=demoMode||lastFixAt>0&&System.currentTimeMillis()-lastFixAt<3000;int level=demoMode?4:!hasFix?0:gpsSatellites>=10?4:gpsSatellites>=7?3:gpsSatellites>=4?2:1;int color=level==0?OFF:GPS_SIGNAL_COLORS[level-1];for(int i=0;i<4;i++){float h=3+i*2.5f;rect.set(x+i*6.5f,y+10-h,x+i*6.5f+4,y+10);style(i<level?color:OFF,1,Paint.Style.FILL);c.drawRect(rect,p);if(i<level){p.setShadowLayer(3,0,0,color);c.drawRect(rect,p);p.clearShadowLayer();}}}
        private int blendColor(int from,int to,float amount){float t=Math.max(0,Math.min(1,amount));int a=(int)(((from>>>24)&255)+(((to>>>24)&255)-((from>>>24)&255))*t),r=(int)(((from>>>16)&255)+(((to>>>16)&255)-((from>>>16)&255))*t),g=(int)(((from>>>8)&255)+(((to>>>8)&255)-((from>>>8)&255))*t),b=(int)((from&255)+((to&255)-(from&255))*t);return Color.argb(a,r,g,b);}
        private float colorEase(float value){float t=Math.max(0f,Math.min(1f,value));return t*t*(3f-2f*t);}
        private int rpmSegmentColor(float rpm){return RpmPalette.colorFor(rpm);}
        private void drawShiftLights(Canvas c,float rpm,float cutRpm){
            final int count=RpmPalette.shiftLightCount();
            final float ledW=10f,ledH=9f,gap=5f,y=244f;
            final float stripW=count*ledW+(count-1)*gap,startX=422f-stripW/2f;
            final long now=SystemClock.elapsedRealtime();
            // Use the unsmoothed, clamped RPM target so the cut flash is not delayed by the gauge animation.
            final boolean warning=cutRpm>=APP_RPM_MAX,flashOn=(now/RpmPalette.flashPeriodMs())%2L==0L;

            // Larger, high-contrast enclosure makes the shift strip legible at a glance.
            rect.set(startX-12f,y-5f,startX+stripW+12f,y+ledH+5f);
            style(0xe916080d,1,Paint.Style.FILL);c.drawRoundRect(rect,8f,8f,p);
            final int cutFlashColor=RpmPalette.shiftFillColor(APP_RPM_MAX);
            style(warning&&flashOn?cutFlashColor:BORDER,warning&&flashOn?1.5f:1f,Paint.Style.STROKE);
            if(warning&&flashOn)p.setShadowLayer(7f,0f,0f,cutFlashColor);
            c.drawRoundRect(rect,8f,8f,p);p.clearShadowLayer();

            for(int i=0;i<count;i++){
                float x=startX+i*(ledW+gap);
                // Use the 12 configured thresholds as six mirrored pairs: center first, then outward.
                int mirroredPair=count/2-1-Math.min(i,count-1-i);
                int thresholdIndex=mirroredPair*2;
                float threshold=(RpmPalette.shiftThreshold(thresholdIndex)+RpmPalette.shiftThreshold(thresholdIndex+1))*.5f;
                int color=RpmPalette.shiftFillColor(threshold);
                boolean active=rpm>=threshold;
                rect.set(x,y,x+ledW,y+ledH);
                style(0xff3e2028,1f,Paint.Style.FILL);c.drawRoundRect(rect,2.5f,2.5f,p);
                if(warning){
                    if(flashOn){style(cutFlashColor,1f,Paint.Style.FILL);p.setShadowLayer(8f,0f,0f,cutFlashColor);c.drawRoundRect(rect,2.5f,2.5f,p);p.clearShadowLayer();}
                }else if(active){
                    style(color,1f,Paint.Style.FILL);p.setShadowLayer(5f,0f,0f,color);c.drawRoundRect(rect,2.5f,2.5f,p);p.clearShadowLayer();
                }
            }
            if(warning)postInvalidateDelayed(30L);
        }
        private void gauge(Canvas c){double rValue=value("rpm");boolean fresh=telemetryFresh();float targetRpm=fresh&&Double.isFinite(rValue)?(float)Math.max(0,Math.min(APP_RPM_MAX,rValue)):0,liveRpm=smoothRpm(targetRpm);long startupElapsed=SystemClock.elapsedRealtime()-startupStartedAt;boolean startup=startupEnabled&&startupElapsed<3000;float rpm=Math.min(APP_RPM_MAX,startup?startupRpm(startupElapsed):liveRpm);if(startup)postInvalidateOnAnimation();float cx=422,cy=177,r=128;rect.set(cx-r,cy-r,cx+r,cy+r);
            // 40-segment tachometer: 0–10,000 RPM, redline starts at 9,000 RPM.
            float fraction=Math.max(0f,Math.min(1f,rpm/APP_RPM_MAX));for(int i=0;i<40;i++){float start=150+i*6;int base=i>=36?REDLINE:OFF;style(base,15,Paint.Style.STROKE);c.drawArc(rect,start,4.3f,false,p);if(fraction>(i/40f)){int color=rpmSegmentColor((i+.5f)*APP_RPM_MAX/40f);style(color,15,Paint.Style.STROKE);p.setShadowLayer(5,0,0,color);c.drawArc(rect,start,4.3f,false,p);p.clearShadowLayer();}}
            for(int i=0;i<=10;i++){float angle=(float)Math.toRadians(150+i*24f),tx=cx+(float)Math.cos(angle)*101,ty=cy+(float)Math.sin(angle)*101+4;txt(c,String.valueOf(i),tx,ty,9,LABEL,speedFonts[speedFontIndex],Paint.Align.CENTER);}
            int rpmColor=rpmSegmentColor(rpm);fixedRpmReadout(c,rpm,startup||fresh&&Double.isFinite(rValue),cx,cy-61,rpmColor);
            float shownSpeed=displaySpeed();int shownKmh=Float.isNaN(shownSpeed)?-1:Math.max(0,Math.min(999,Math.round(shownSpeed)));String speed=startup?String.format(Locale.ROOT,"%03d",Math.round(startupSpeed(startupElapsed))):shownKmh<0?"---":String.format(Locale.ROOT,"%03d",shownKmh);fixedDigitSpeed(c,speed,cx,cy+21,76,speedFonts[speedFontIndex]);txt(c,"KM/H",cx,cy+43,15,activeDigitGlow(SystemClock.elapsedRealtime()),speedFonts[speedFontIndex],Paint.Align.CENTER);drawShiftLights(c,rpm,startup?rpm:targetRpm);
            if(startup)fitTxt(c,"INICIANDO...",cx,cy+96,9,180,RED_TEXT,speedFonts[speedFontIndex],Paint.Align.CENTER);boolean gpsFresh=demoMode||lastFixAt>0&&System.currentTimeMillis()-lastFixAt<3000;boolean currentSpeed=!demoMode&&lastGoodSpeedAt>0&&System.currentTimeMillis()-lastGoodSpeedAt<2500&&Float.isFinite(filtered);String accuracy=startup?"":demoMode?"DEMO · VELOCIDADE SIMULADA":currentSpeed&&Float.isFinite(speedAccuracy)?"GPS EST. ±"+fmt(speedAccuracy)+" KM/H · 68%":currentSpeed?"GPS SEM ESTIMATIVA DE ERRO":gpsFresh?"GPS SEM LEITURA DE VELOCIDADE":"AGUARDANDO GPS";if(!startup&&!accuracy.isEmpty())fitTxt(c,accuracy,cx,cy+100,9,180,currentSpeed?LABEL:RED_TEXT,speedFonts[speedFontIndex],Paint.Align.CENTER);
        }
        private int ecuFeatureState(int feature){return BridgeService.featureState(feature);}
        private void drawFeatureToggles(Canvas c){
            float[] xs={239,369,499};float y=285,w=108,h=101;
            for(int i=0;i<3;i++){
                int actual=demoMode?(demoFeatures[i]?1:0):ecuFeatureState(i);Bitmap image=featureModules[i][actual==1?1:0];
                if(image==null)continue;
                rect.set(xs[i],y,xs[i]+w,y+h);style(Color.WHITE,1,Paint.Style.FILL);p.setFilterBitmap(true);c.drawBitmap(image,null,rect,p);p.setFilterBitmap(false);
            }
        }
        private void toggleEcuFeature(int feature){int state=ecuFeatureState(feature);android.util.Log.i("GarageTouch","feature hit="+feature+" demo="+demoMode+" state="+state+" ready="+BridgeService.ready);if(demoMode){demoFeatures[feature]=!demoFeatures[feature];invalidate();return;}if(state<0){android.widget.Toast.makeText(MainActivity.this,"Conecte o Bluetooth ao Athlon",android.widget.Toast.LENGTH_SHORT).show();return;}boolean enabled=state!=1;BridgeService.requestFeature(feature,enabled,(success,value,message)->{android.widget.Toast.makeText(MainActivity.this,message,android.widget.Toast.LENGTH_SHORT).show();if(cockpit!=null)cockpit.invalidate();});}
        private void drawOverlay(Canvas c){style(0xd907070a,1,Paint.Style.FILL);c.drawRect(0,0,844,390,p);rect.set(140,32,704,358);style(0xff10080c,1,Paint.Style.FILL);c.drawRoundRect(rect,12,12,p);style(BORDER,1,Paint.Style.STROKE);c.drawRoundRect(rect,12,12,p);if(overlay==1)drawHistory(c);else drawDetail(c);}
        private void drawHistory(Canvas c){txt(c,"HISTÓRICO DE PASSEIOS",422,57,15,WHITE,orbitronBold,Paint.Align.CENTER);txt(c,rideSyncState.toUpperCase(Locale.ROOT)+" · SEM COORDENADAS",422,75,9,LABEL,rajdhaniBold,Paint.Align.CENTER);int n=Math.min(6,rideRows.size());if(n==0)txt(c,"AINDA NÃO HÁ SESSÕES SALVAS",422,185,14,LABEL,rajdhani,Paint.Align.CENTER);for(int i=0;i<n;i++){RideRow row=rideRows.get(i);int y=106+i*37;txt(c,new SimpleDateFormat("dd/MM · HH:mm",Locale.getDefault()).format(new Date(row.started)),174,y,11,LABEL,rajdhaniBold,Paint.Align.LEFT);txt(c,fmt((float)(row.distance/1000))+" km   ·   "+String.format(Locale.ROOT,"%.0f km/h",row.max)+"   ·   "+row.samples+" amostras",390,y,11,WHITE,rajdhaniBold,Paint.Align.LEFT);txt(c,row.synced?"VM ✓":"LOCAL",667,y,10,row.synced?0xff7fe0b0:RED_TEXT,rajdhaniBold,Paint.Align.RIGHT);}button(c,"FECHAR",647);}
        private void drawDetail(Canvas c){RideRow row=findRide(selectedRide);if(row==null){overlay=1;return;}txt(c,"SESSÃO GPS · "+row.id.substring(0,8),422,58,13,WHITE,orbitronBold,Paint.Align.CENTER);txt(c,"MÁXIMA "+String.format(Locale.ROOT,"%.0f km/h",row.max)+"     DISTÂNCIA "+fmt((float)(row.distance/1000))+" km     AMOSTRAS "+row.samples,422,81,12,LABEL,rajdhaniBold,Paint.Align.CENTER);rect.set(190,103,654,274);style(BORDER,1,Paint.Style.STROKE);c.drawRoundRect(rect,6,6,p);ArrayList<Float> values=new ArrayList<>();try(Cursor rows=rideStore.samples(row.id)){while(rows.moveToNext())values.add(rows.getFloat(3));}if(values.size()>1){float maximum=Math.max(1,(float)row.max);style(NEON,2,Paint.Style.STROKE);p.setShadowLayer(5,0,0,NEON);for(int i=1;i<values.size();i++){float x1=196+(i-1)*450f/(values.size()-1),x2=196+i*450f/(values.size()-1);c.drawLine(x1,267-values.get(i-1)/maximum*150,x2,267-values.get(i)/maximum*150,p);}p.clearShadowLayer();}button(c,"EXPORTAR CSV",385);button(c,"VOLTAR",647);}
        private RideRow findRide(String id){for(RideRow r:rideRows)if(r.id.equals(id))return r;return null;}
        private void button(Canvas c,String value,float x){rect.set(x-48,319,x+48,345);style(0xff1a080e,1,Paint.Style.FILL);c.drawRoundRect(rect,6,6,p);style(NEON,1,Paint.Style.STROKE);c.drawRoundRect(rect,6,6,p);txt(c,value,x,337,10,WHITE,rajdhaniBold,Paint.Align.CENTER);}
        @Override public boolean onTouchEvent(MotionEvent e){float x=e.getX()/(getWidth()/844f),y=e.getY()/(getHeight()/390f);if(e.getAction()==MotionEvent.ACTION_UP)android.util.Log.i("GarageTouch","raw="+e.getX()+","+e.getY()+" mapped="+x+","+y+" overlay="+overlay+" settings="+settingsOpen);
            if(e.getAction()==MotionEvent.ACTION_DOWN){downX=x;downY=y;touchDownAt=SystemClock.elapsedRealtime();moved=false;if(overlay==0&&!settingsOpen&&y>=285&&y<=386){float[] tx={239,369,499};for(int i=0;i<3;i++)if(x>=tx[i]&&x<=tx[i]+108){vibrateFeatureSwitch();break;}}wallpaperDragging=settingsOpen&&settingsPage==1&&x>=220&&x<=624&&y>=56&&y<=243;dragStartPanX=draftPanX;dragStartPanY=draftPanY;if(settingsOpen&&settingsPage==1){if(y>=256&&y<=276){draftZoom=1f+Math.max(0,Math.min(1,(x-300)/324f));invalidate();}else if(y>=279&&y<=301){draftOpacity=Math.max(0,Math.min(1,(x-300)/324f));invalidate();}}return true;}
            if(e.getAction()==MotionEvent.ACTION_MOVE){if(Math.abs(y-downY)>8||Math.abs(x-downX)>8)moved=true;if(settingsOpen&&settingsPage==1){if(wallpaperDragging){if(draftWallpaper!=null){float base=Math.max(404f/draftWallpaper.getWidth(),187f/draftWallpaper.getHeight())*draftZoom,overflowX=Math.max(1,draftWallpaper.getWidth()*base-404),overflowY=Math.max(1,draftWallpaper.getHeight()*base-187);draftPanX=Math.max(-1,Math.min(1,dragStartPanX+(x-downX)/(overflowX/2f)));draftPanY=Math.max(-1,Math.min(1,dragStartPanY+(y-downY)/(overflowY/2f)));}}else if(downY>=256&&downY<=276)draftZoom=1f+Math.max(0,Math.min(1,(x-300)/324f));else if(downY>=279&&downY<=301)draftOpacity=Math.max(0,Math.min(1,(x-300)/324f));invalidate();}return true;}
            if(e.getAction()==MotionEvent.ACTION_UP){long held=SystemClock.elapsedRealtime()-touchDownAt;
                if(overlay==0&&settingsOpen){

                    if(settingsPage==2){
                        if(y>=114&&y<=160&&x>=265&&x<=578){int selected=Math.max(0,Math.min(UI_THEME_NAMES.length-1,(int)((x-269)/62)));applyUiTheme(selected);getPreferences(MODE_PRIVATE).edit().putInt("ui_theme",selected).apply();}
                        else if(y>=210&&y<=270&&x>=265&&x<=580){int mode=x<422?0:1;RpmPalette.setColorMode(mode);getPreferences(MODE_PRIVATE).edit().putInt("rpm_color_mode",mode).apply();}
                        else if(y>=318&&y<=350){if(x<420)settingsPage=0;else settingsOpen=false;}
                        else if(y<20||y>370||x<240||x>604){settingsPage=0;}
                    }else if(settingsPage==1){wallpaperDragging=false;if(moved&&downX>=220&&downX<=624&&downY>=56&&downY<=243){invalidate();performClick();return true;}if(y>=317&&y<=344){if(x>=210&&x<=326)openWallpaperPicker();else if(x>=326&&x<=434)removeWallpaper();else if(x>=434&&x<=542){cancelWallpaperEdit();}else if(x>=542&&x<=652)saveWallpaper();}
                        else if(y<20||y>370||x<100||x>744){cancelWallpaperEdit();settingsOpen=false;}
                    }else{
                        if(x>=500&&x<=584&&y>=40&&y<=68){settingsPage=2;}else if(x>=500&&x<=580&&y>=78&&y<=119){demoMode=!demoMode;if(demoMode){demoStartedAt=SystemClock.elapsedRealtime();demoSessionTopSpeedKmh=0;demoSessionDistanceMeters=0;demoStatsLastAt=demoStartedAt;}else demoStatsLastAt=0;}
                        else if(x>=500&&x<=580&&y>=127&&y<=168){startupEnabled=!startupEnabled;getPreferences(MODE_PRIVATE).edit().putBoolean("startup_animation",startupEnabled).apply();}
                        else if(x>=500&&x<=580&&y>=176&&y<=217){maxBrightnessOnStartup=!maxBrightnessOnStartup;getPreferences(MODE_PRIVATE).edit().putBoolean("max_brightness_startup",maxBrightnessOnStartup).apply();setWindowBrightness(maxBrightnessOnStartup?1f:WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);}
                        else if(x>=500&&x<=584&&y>=222&&y<=264){beginWallpaperEdit();}
                        else if(x>=500&&x<=584&&y>=276&&y<=310){otaUiStatus="BAIXANDO PACOTES…";invalidate();RpmPalette.checkNow(MainActivity.this,status->{otaUiStatus=status;if(cockpit!=null)cockpit.invalidate();});}
                        else if(x<240||x>604||y<35||y>355||y>=322){settingsOpen=false;}
                    }
                    invalidate();performClick();return true;
                }
                if(overlay==0&&x>=790&&x<=835&&y>=3&&y<=53){shutdownGarageAndExit();performClick();return true;}
                if(overlay==0&&x>=742&&x<=782&&y>=3&&y<=53){settingsOpen=true;settingsPage=0;otaUiStatus=RpmPalette.status();invalidate();performClick();return true;}
                if(overlay==0&&moved&&downX>=280&&downX<=565&&downY>=80&&downY<=270&&Math.abs(x-downX)>=50&&Math.abs(y-downY)<45){speedFontIndex=Math.floorMod(speedFontIndex+(x<downX?1:-1),speedFonts.length);getPreferences(MODE_PRIVATE).edit().putInt("speed_font",speedFontIndex).apply();android.widget.Toast.makeText(MainActivity.this,"FONTE "+(speedFontIndex+1)+"/"+speedFonts.length+" · "+speedFontNames[speedFontIndex],android.widget.Toast.LENGTH_SHORT).show();invalidate();performClick();return true;}
                if(overlay==0&&moved&&downX>=280&&downX<=565&&downY>=80&&downY<=270&&Math.abs(y-downY)>=50&&Math.abs(x-downX)<45){speedStyleIndex=Math.floorMod(speedStyleIndex+(y<downY?1:-1),digitStyleNames.length);getPreferences(MODE_PRIVATE).edit().putInt("speed_style",speedStyleIndex).apply();android.widget.Toast.makeText(MainActivity.this,"ESTILO "+(speedStyleIndex+1)+"/"+digitStyleNames.length+" · "+digitStyleNames[speedStyleIndex],android.widget.Toast.LENGTH_SHORT).show();invalidate();performClick();return true;}
                if(overlay==0&&y>=285&&y<=386){float[] tx={239,369,499};for(int i=0;i<3;i++)if(x>=tx[i]&&x<=tx[i]+108){android.util.Log.i("GarageTouch","feature region index="+i+" x="+x+" y="+y);toggleEcuFeature(i);invalidate();performClick();return true;}}if(overlay==0&&x>=622&&x<=822&&y>=57&&y<=109){startBluetoothFlow();performClick();return true;}if(overlay==0&&x>=22&&x<=222&&y>=254&&y<=328){if(demoMode){android.widget.Toast.makeText(MainActivity.this,"DEMO · passeio não será salvo",android.widget.Toast.LENGTH_SHORT).show();}else if(held>=600){refreshRides();overlay=1;}else toggleTrip();invalidate();performClick();return true;}
                if(overlay==1){if(x>=600&&y>=310){overlay=0;}else{int i=(int)((y-90)/37);if(i>=0&&i<Math.min(6,rideRows.size())){selectedRide=rideRows.get(i).id;overlay=2;}}invalidate();return true;}
                if(overlay==2){if(y>=305&&x>330&&x<485)shareCsv(selectedRide);else if(y>=305&&x>=590){overlay=1;refreshRides();}invalidate();return true;}return true;}return true;}
        @Override public boolean performClick(){super.performClick();return true;}
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){super.onActivityResult(requestCode,resultCode,data);if(requestCode==WALLPAPER_PICK_REQUEST){if(resultCode==RESULT_OK&&data!=null&&data.getData()!=null){Uri uri=data.getData();try{getContentResolver().takePersistableUriPermission(uri,data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}decodeWallpaperAsync(uri,true);}return;}if(requestCode==7304){top.redsystems.garage.OtaUpdater.check(this,this,true,null);return;}if(requestCode==7305){otaUiStatus=resultCode==RESULT_OK?"ATUALIZAÇÃO CONCLUÍDA":"INSTALAÇÃO CANCELADA PELO ANDROID";if(cockpit!=null)cockpit.invalidate();top.redsystems.garage.OtaUpdater.check(this,this,true,null);return;}if(requestCode==12){bluetoothEnablePrompt=false;BluetoothManager manager=getSystemService(BluetoothManager.class);BluetoothAdapter adapter=manager==null?null:manager.getAdapter();if(resultCode==RESULT_OK&&adapter!=null&&adapter.isEnabled())startBluetoothFlow();else{BridgeService.status="Bluetooth desligado · toque para ativar";ensureGpsPermission();if(cockpit!=null)cockpit.invalidate();}}}
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){super.onRequestPermissionsResult(code,permissions,results);if(code==10){if(hasLocationPermission())startGps();if(cockpit!=null)cockpit.invalidate();startBluetoothFlow();}else if(code==11){if(hasBluetoothPermissions())startBluetoothFlow();else{BridgeService.status="Permissão Bluetooth não concedida · toque para tentar";ensureGpsPermission();if(cockpit!=null)cockpit.invalidate();}}}
    @Override public void onProviderEnabled(String provider){if(LocationManager.GPS_PROVIDER.equals(provider))startGps();}
    @Override public void onProviderDisabled(String provider){if(LocationManager.GPS_PROVIDER.equals(provider)){currentLocation=null;filtered=Float.NaN;if(cockpit!=null)cockpit.invalidate();}}
    @Override public void onStatusChanged(String provider,int status,Bundle extras){}
    @Override protected void onResume(){super.onResume();top.redsystems.garage.OtaUpdater.setForegroundActivity(this);if(maxBrightnessOnStartup)setWindowBrightness(1f);if(cockpit!=null)cockpit.replayStartupCheck();top.redsystems.garage.OtaUpdater.schedule(this);boolean forced=getIntent()!=null&&getIntent().getBooleanExtra("ota_check_now",false);if(forced)getIntent().removeExtra("ota_check_now");top.redsystems.garage.OtaUpdater.check(this,this,forced,null);RpmPalette.checkIfDue(this,status->{otaUiStatus=status;if(cockpit!=null)cockpit.invalidate();});}
    @Override protected void onPause(){top.redsystems.garage.OtaUpdater.clearForegroundActivity(this);super.onPause();}
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);if(intent!=null&&intent.getBooleanExtra("ota_check_now",false)){intent.removeExtra("ota_check_now");top.redsystems.garage.OtaUpdater.check(this,this,true,null);}}
    private void shutdownGarageAndExit(){
        if(closingGarage)return;closingGarage=true;handler.removeCallbacks(clock);
        if(locationStarted){try{locationManager.removeUpdates(this);if(gnssCallback!=null)locationManager.unregisterGnssStatusCallback(gnssCallback);}catch(Exception ignored){}locationStarted=false;}
        try{stopService(new Intent(this,BridgeService.class));}catch(Exception ignored){}
        try{if(RideTrackerService.running)startService(new Intent(this,RideTrackerService.class).setAction("stop"));}catch(Exception ignored){}
        try{stopService(new Intent(this,RideTrackerService.class));}catch(Exception ignored){}
        try{android.app.job.JobScheduler jobs=getSystemService(android.app.job.JobScheduler.class);if(jobs!=null)jobs.cancel(7303);}catch(Exception ignored){}
        try{if(rideStore!=null)rideStore.close();}catch(Exception ignored){}
        try{network.shutdownNow();}catch(Exception ignored){}
        finishAndRemoveTask();
    }
    @Override protected void onDestroy(){disposed=true;handler.removeCallbacks(clock);if(locationStarted){try{locationManager.removeUpdates(this);if(gnssCallback!=null)locationManager.unregisterGnssStatusCallback(gnssCallback);}catch(SecurityException ignored){}}network.shutdown();if(rideStore!=null)rideStore.close();super.onDestroy();}
}
