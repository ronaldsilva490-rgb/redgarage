package top.redsystems.speedometer;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.UUID;

/** Durable local GPS session history. Coordinates are deliberately not stored. */
final class GpsRideStore extends SQLiteOpenHelper {
    GpsRideStore(Context c){super(c,"red-gps-rides.db",null,1);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE rides(id TEXT PRIMARY KEY,started INTEGER NOT NULL,ended INTEGER NOT NULL DEFAULT 0,duration INTEGER NOT NULL DEFAULT 0,distance REAL NOT NULL DEFAULT 0,max_speed REAL NOT NULL DEFAULT 0,sample_count INTEGER NOT NULL DEFAULT 0,last_sample INTEGER NOT NULL DEFAULT 0,closed INTEGER NOT NULL DEFAULT 0,synced INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE samples(ride TEXT NOT NULL REFERENCES rides(id),idx INTEGER NOT NULL,elapsed INTEGER NOT NULL,at INTEGER NOT NULL,speed REAL NOT NULL,speed_accuracy REAL NOT NULL,PRIMARY KEY(ride,idx))");
        db.execSQL("CREATE INDEX sample_ride_time ON samples(ride,elapsed)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){}
    synchronized String start(){String id=UUID.randomUUID().toString();ContentValues v=new ContentValues();v.put("id",id);v.put("started",System.currentTimeMillis());getWritableDatabase().insertOrThrow("rides",null,v);return id;}
    synchronized void append(String id,long elapsed,float speed,float accuracy,float distanceDelta){SQLiteDatabase db=getWritableDatabase();db.beginTransactionNonExclusive();try{
        int index;long last;try(Cursor c=db.rawQuery("SELECT sample_count,last_sample FROM rides WHERE id=? AND closed=0",new String[]{id})){if(!c.moveToFirst())return;index=c.getInt(0);last=c.getLong(1);}
        db.execSQL("UPDATE rides SET distance=distance+? WHERE id=?",new Object[]{Math.max(0,distanceDelta),id});long at=System.currentTimeMillis();if(at-last<850){db.setTransactionSuccessful();return;}
        ContentValues s=new ContentValues();s.put("ride",id);s.put("idx",index);s.put("elapsed",elapsed);s.put("at",at);s.put("speed",Math.max(0,speed));if(accuracy<0)s.putNull("speed_accuracy");else s.put("speed_accuracy",accuracy);db.insertOrThrow("samples",null,s);
        db.execSQL("UPDATE rides SET duration=?,max_speed=MAX(max_speed,?),sample_count=sample_count+1,last_sample=? WHERE id=?",new Object[]{elapsed,Math.max(0,speed),at,id});db.setTransactionSuccessful();
    }finally{db.endTransaction();}}
    synchronized void finish(String id,boolean interrupted){if(id==null)return;long now=System.currentTimeMillis();getWritableDatabase().execSQL("UPDATE rides SET ended=?,duration=MAX(duration,?-started),closed=1 WHERE id=? AND closed=0",new Object[]{now,now,id});}
    synchronized void recoverOpen(){long now=System.currentTimeMillis();getWritableDatabase().execSQL("UPDATE rides SET ended=started+duration,closed=1 WHERE closed=0");}
    synchronized Cursor list(){return getReadableDatabase().rawQuery("SELECT id,started,ended,duration,distance,max_speed,sample_count,closed,synced FROM rides ORDER BY started DESC LIMIT 100",null);}
    synchronized Cursor samples(String id){return getReadableDatabase().rawQuery("SELECT idx,elapsed,at,speed,speed_accuracy FROM samples WHERE ride=? ORDER BY idx",new String[]{id});}
    synchronized Cursor pending(){return getReadableDatabase().rawQuery("SELECT id,started,ended,duration,distance,max_speed,sample_count FROM rides WHERE closed=1 AND synced=0 ORDER BY started LIMIT 1",null);}
    synchronized void markSynced(String id){getWritableDatabase().execSQL("UPDATE rides SET synced=1 WHERE id=?",new Object[]{id});}
}
