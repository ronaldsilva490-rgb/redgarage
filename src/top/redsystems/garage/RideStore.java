package top.redsystems.garage;
import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import org.json.*;
import java.time.Instant;

/** Durable outbox. Acknowledgement never deletes the local copy. */
public final class RideStore extends SQLiteOpenHelper {
 private static RideStore instance;
 public static synchronized RideStore get(Context c){if(instance==null)instance=new RideStore(c.getApplicationContext());return instance;}
 private RideStore(Context c){super(c,"rides-v1.db",null,1);setWriteAheadLoggingEnabled(true);}
 public void onConfigure(SQLiteDatabase db){db.setForeignKeyConstraintsEnabled(true);db.execSQL("PRAGMA synchronous=FULL");}
 public void onCreate(SQLiteDatabase db){
  db.execSQL("CREATE TABLE rides(id TEXT PRIMARY KEY,started TEXT NOT NULL,ended TEXT,reason TEXT NOT NULL DEFAULT '',closed INTEGER NOT NULL DEFAULT 0,total INTEGER NOT NULL DEFAULT 0,acked INTEGER NOT NULL DEFAULT -1,version INTEGER NOT NULL DEFAULT 1,synced_version INTEGER NOT NULL DEFAULT 0,descriptor TEXT NOT NULL DEFAULT '{}')");
  db.execSQL("CREATE TABLE frames(ride TEXT NOT NULL REFERENCES rides(id),idx INTEGER NOT NULL,captured TEXT NOT NULL,elapsed INTEGER NOT NULL,wire TEXT NOT NULL,PRIMARY KEY(ride,idx))");
 }
 public void onUpgrade(SQLiteDatabase db,int old,int version){throw new IllegalStateException("Migração não implementada; dados preservados");}
 public synchronized void recoverInterrupted(){getWritableDatabase().execSQL("UPDATE rides SET closed=1,ended=COALESCE((SELECT captured FROM frames WHERE ride=rides.id ORDER BY idx DESC LIMIT 1),started),reason='app_interrupted',version=version+1 WHERE closed=0");}
 public synchronized void start(String id){ContentValues v=new ContentValues();v.put("id",id);v.put("started",Instant.now().toString());getWritableDatabase().insertOrThrow("rides",null,v);}
 public synchronized void descriptor(String id,JSONObject descriptor)throws JSONException{JSONObject safe=new JSONObject();for(String key:new String[]{"v","r","b","hwt"})if(descriptor.has(key))safe.put(key,descriptor.get(key));ContentValues v=new ContentValues();v.put("descriptor",safe.toString());getWritableDatabase().execSQL("UPDATE rides SET descriptor=?,version=version+1 WHERE id=? AND closed=0",new Object[]{safe.toString(),id});}
 public synchronized void append(String id,String captured,long elapsed,String wire){SQLiteDatabase db=getWritableDatabase();db.beginTransactionNonExclusive();try{
  int index;try(Cursor c=db.rawQuery("SELECT total FROM rides WHERE id=? AND closed=0",new String[]{id})){if(!c.moveToFirst())return;index=c.getInt(0);}
  ContentValues v=new ContentValues();v.put("ride",id);v.put("idx",index);v.put("captured",captured);v.put("elapsed",elapsed);v.put("wire",wire);db.insertOrThrow("frames",null,v);db.execSQL("UPDATE rides SET total=total+1 WHERE id=?",new Object[]{id});db.setTransactionSuccessful();
 }finally{db.endTransaction();}}
 public synchronized void finish(String id,String reason){if(id==null)return;ContentValues v=new ContentValues();v.put("closed",1);v.put("ended",Instant.now().toString());v.put("reason",reason);SQLiteDatabase db=getWritableDatabase();db.beginTransactionNonExclusive();try{int changed=db.update("rides",v,"id=? AND closed=0",new String[]{id});if(changed>0)db.execSQL("UPDATE rides SET version=version+1 WHERE id=?",new Object[]{id});db.setTransactionSuccessful();}finally{db.endTransaction();}}
 public synchronized JSONObject nextBatch()throws JSONException{SQLiteDatabase db=getReadableDatabase();db.beginTransactionNonExclusive();try{
  try(Cursor c=db.rawQuery("SELECT id,started,ended,reason,closed,total,acked,version,descriptor FROM rides WHERE acked<total-1 OR synced_version<version ORDER BY started LIMIT 1",null)){
   if(!c.moveToFirst())return null;
   String id=c.getString(0);JSONObject ride=new JSONObject().put("id",id).put("startedAt",c.getString(1)).put("endedAt",c.isNull(2)?JSONObject.NULL:c.getString(2)).put("reason",c.getString(3)).put("closed",c.getInt(4)!=0).put("totalFrames",c.getInt(5)).put("version",c.getInt(7)).put("descriptor",new JSONObject(c.getString(8)));
   JSONArray frames=new JSONArray();try(Cursor f=db.rawQuery("SELECT idx,captured,elapsed,wire FROM frames WHERE ride=? AND idx>? ORDER BY idx LIMIT 100",new String[]{id,Integer.toString(c.getInt(6))})){while(f.moveToNext())frames.put(new JSONObject().put("index",f.getInt(0)).put("capturedAt",f.getString(1)).put("elapsedMs",f.getLong(2)).put("wireHex",f.getString(3)));}
   db.setTransactionSuccessful();return new JSONObject().put("moduleId","76551").put("ride",ride).put("frames",frames);
  }
 }finally{db.endTransaction();}}
 public synchronized void acknowledge(JSONObject batch,JSONObject ack)throws JSONException{JSONObject ride=batch.getJSONObject("ride");int through=ack.getInt("through"),version=ride.getInt("version");if(!ride.getString("id").equals(ack.getString("id"))||through< -1||through>=ride.getInt("totalFrames")||ack.getInt("version")<version)throw new IllegalArgumentException("Confirmação inválida");getWritableDatabase().execSQL("UPDATE rides SET acked=MAX(acked,?),synced_version=MAX(synced_version,?) WHERE id=?",new Object[]{through,version,ride.getString("id")});}
 public synchronized String summary(){try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*),COALESCE(SUM(total),0),COALESCE(SUM(total-acked-1),0),COALESCE(SUM(CASE WHEN acked<total-1 OR synced_version<version THEN 1 ELSE 0 END),0) FROM rides",null)){c.moveToFirst();return c.getInt(0)+" percursos no celular · "+c.getLong(1)+" amostras\n"+c.getLong(2)+" amostras / "+c.getInt(3)+" percursos aguardando sincronização";}}
 public synchronized boolean hasPending(){try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM rides WHERE acked<total-1 OR synced_version<version LIMIT 1",null)){return c.moveToFirst();}}
 public synchronized long[] counts(){try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*),COALESCE(SUM(total),0),COALESCE(SUM(total-acked-1),0),COALESCE(SUM(CASE WHEN acked<total-1 OR synced_version<version THEN 1 ELSE 0 END),0) FROM rides",null)){c.moveToFirst();return new long[]{c.getLong(0),c.getLong(1),c.getLong(2),c.getLong(3)};}}
}
