package top.redsystems.garage;
import java.io.*;
import java.util.*;
public final class Protocol {
 public static byte[] encode(int seq,byte[] p){ByteArrayOutputStream o=new ByteArrayOutputStream();o.write(13);int prev=-1;byte[] b=new byte[p.length+3];b[0]=(byte)seq;System.arraycopy(p,0,b,1,p.length);b[b.length-1]=b[b.length-2]=(byte)204;for(byte x:b){int n=x&255;if(prev==65&&n==84){o.write(92);o.write(14);}if(n==13||n==10||n==14||n==92)o.write(92);o.write(n);prev=n;}o.write(10);return o.toByteArray();}
 public static String hex(byte[] b){char[] digits="0123456789abcdef".toCharArray(),out=new char[b.length*2];for(int i=0;i<b.length;i++){int n=b[i]&255;out[i*2]=digits[n>>>4];out[i*2+1]=digits[n&15];}return new String(out);}
 public static class Frame {public int seq;public byte[] payload,wire;Frame(byte[] b,byte[] w){seq=b[0]&255;payload=Arrays.copyOfRange(b,1,b.length-2);wire=w;}}
 public interface Sink{void frame(Frame f);}
 public int errors=0;public String badPrefix="";ByteArrayOutputStream body=null,wire;boolean escaped;
 public synchronized void feed(byte[] chunk,Sink sink){for(byte x:chunk){int n=x&255;if(body==null){if(n==13){body=new ByteArrayOutputStream();wire=new ByteArrayOutputStream();wire.write(n);escaped=false;}continue;}wire.write(n);if(wire.size()>65536){errors++;body=null;continue;}if(escaped){body.write(n);escaped=false;}else if(n==92)escaped=true;else if(n==14){}else if(n==13){errors++;body.reset();wire.reset();wire.write(n);}else if(n==10){byte[] b=body.toByteArray();if(b.length>=4&&(b[b.length-1]&255)==204&&(b[b.length-2]&255)==204)sink.frame(new Frame(b,wire.toByteArray()));else{errors++;badPrefix=hex(Arrays.copyOf(b,Math.min(32,b.length)));}body=null;}else body.write(n);}}
}
