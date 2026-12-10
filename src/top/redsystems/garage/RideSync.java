package top.redsystems.garage;
import android.app.job.*;
import android.content.*;
import android.net.Network;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

public final class RideSync extends JobService {
 public static volatile String state="Sincronização aguardando internet";
 static final int JOB=765510;
 public static boolean offline(Context c){return c.getSharedPreferences("rides",0).getBoolean("offline",false);}
 public static void kick(Context c){c.getSystemService(JobScheduler.class).cancel(JOB);schedule(c);}
 public static void schedule(Context c){JobScheduler scheduler=c.getSystemService(JobScheduler.class);if(scheduler.getPendingJob(JOB)==null)scheduler.schedule(new JobInfo.Builder(JOB,new ComponentName(c,RideSync.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());}
 public static synchronized boolean one(Context c)throws Exception{if(offline(c)){state="Modo offline: gravando apenas no celular";return false;}RideStore store=RideStore.get(c);JSONObject batch=store.nextBatch();if(batch==null){state="Cópias locais sincronizadas com a VM";return false;}
  HttpURLConnection connection=(HttpURLConnection)new URL("https://redsystems.top/athlon/api/rides/sync").openConnection();
  try{connection.setConnectTimeout(4000);connection.setReadTimeout(6000);connection.setRequestMethod("POST");connection.setDoOutput(true);connection.setRequestProperty("Content-Type","application/json");String token=Vault.load(c);if(!token.isEmpty())connection.setRequestProperty("Authorization","Bearer "+token);byte[] bytes=batch.toString().getBytes(StandardCharsets.UTF_8);connection.setFixedLengthStreamingMode(bytes.length);try(OutputStream out=connection.getOutputStream()){out.write(bytes);}if(connection.getResponseCode()!=200)throw new IOException("HTTP "+connection.getResponseCode());JSONObject ack;try(InputStream in=connection.getInputStream()){ack=new JSONObject(new String(in.readAllBytes(),StandardCharsets.UTF_8));}store.acknowledge(batch,ack);state="Percursos sincronizando com a VM";return true;}finally{connection.disconnect();}
 }
 volatile boolean stopped=false;
 public boolean onStartJob(JobParameters params){stopped=false;new Thread(()->{boolean retry=false;try{if(!BridgeService.running)RideStore.get(this).recoverInterrupted();for(int i=0;i<120&&!stopped&&one(this);i++){}retry=RideStore.get(this).hasPending();}catch(Exception e){state="Offline: cópia preservada no celular ("+e.getMessage()+")";retry=true;}finally{if(!stopped)jobFinished(params,retry);}},"ride-sync-job").start();return true;}
 public boolean onStopJob(JobParameters params){stopped=true;return true;}
}
