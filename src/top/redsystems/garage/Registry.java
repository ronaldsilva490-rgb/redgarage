package top.redsystems.garage;
import java.util.*;
public final class Registry {
 public static final Map<String,int[]> TABLES=new HashMap<>();
 static {
 TABLES.put("x8200",new int[]{1,1,1});
 TABLES.put("x8210",new int[]{32,1,1});
 TABLES.put("x0240",new int[]{32,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31});
 TABLES.put("x0280",new int[]{32,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31});
 TABLES.put("x13F0",new int[]{8,2,1});
 TABLES.put("x0990",new int[]{8,2,1});
 TABLES.put("x09A0",new int[]{32,2,1});
 TABLES.put("x0D00",new int[]{32,2,1});
 TABLES.put("x09E0",new int[]{16,2,1});
 TABLES.put("x82C0",new int[]{32,1,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31});
 TABLES.put("x0300",new int[]{12,2,1,0,1,2,3,4,5,6,7,8,9,10,11});
 TABLES.put("x0320",new int[]{12,2,1,0,1,2,3,4,5,6,7,8,9,10,11});
 TABLES.put("x0340",new int[]{12,2,1,0,1,2,3,4,5,6,7,8,9,10,11});
 TABLES.put("x2A00",new int[]{32,2,1});
 TABLES.put("x2A40",new int[]{32,2,1});
 TABLES.put("x2A80",new int[]{32,2,1});
 TABLES.put("x2B00",new int[]{32,2,1});
 TABLES.put("x2B40",new int[]{32,2,1});
 TABLES.put("x2B80",new int[]{32,2,1});
 TABLES.put("x0360",new int[]{8,2,1});
 TABLES.put("x0380",new int[]{16,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15});
 TABLES.put("x1380",new int[]{8,2,1,0,1,2,3,4,5,6,7});
 TABLES.put("x03C0",new int[]{16,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15});
 TABLES.put("x0400",new int[]{16,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15});
 TABLES.put("x0420",new int[]{6,2,1,0,1,2,3,4,5});
 TABLES.put("x0440",new int[]{6,2,1,0,1,2,3,4,5});
 TABLES.put("x0460",new int[]{6,2,1,0,1,2,3,4,5});
 TABLES.put("x0580",new int[]{32,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31});
 TABLES.put("x0600",new int[]{32,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31});
 TABLES.put("x0940",new int[]{16,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15});
 TABLES.put("x0D40",new int[]{16,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15});
 TABLES.put("x0D80",new int[]{16,2,1});
 TABLES.put("x0DA0",new int[]{16,2,1});
 TABLES.put("x0E00",new int[]{16,2,1});
 TABLES.put("x0E40",new int[]{32,2,1});
 TABLES.put("x0E80",new int[]{32,2,1});
 TABLES.put("x0F00",new int[]{64,2,1});
 TABLES.put("x0F80",new int[]{32,2,1});
 TABLES.put("x3000",new int[]{8,2,1,0});
 TABLES.put("x3010",new int[]{8,2,1});
 TABLES.put("x3020",new int[]{8,2,1});
 TABLES.put("x3030",new int[]{8,2,1});
 TABLES.put("x3100",new int[]{16,2,1,0,1,2,8,9});
 TABLES.put("x3200",new int[]{16,2,1});
 TABLES.put("x0980",new int[]{8,2,1,0,1,2,3});
 TABLES.put("x1000",new int[]{32,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31});
 TABLES.put("x1040",new int[]{32,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31});
 TABLES.put("x1080",new int[]{32,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31});
 TABLES.put("x10C0",new int[]{32,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31});
 TABLES.put("x1100",new int[]{32,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31});
 TABLES.put("x1140",new int[]{32,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31});
 TABLES.put("x1180",new int[]{32,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31});
 TABLES.put("x11C0",new int[]{32,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31});
 TABLES.put("x1200",new int[]{32,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31});
 TABLES.put("x1240",new int[]{32,2,1});
 TABLES.put("x1400",new int[]{32,2,1});
 TABLES.put("x1440",new int[]{32,2,1});
 TABLES.put("x1480",new int[]{32,2,1});
 TABLES.put("x14C0",new int[]{32,2,1});
 TABLES.put("x1500",new int[]{32,2,1});
 TABLES.put("x1540",new int[]{32,2,1});
 TABLES.put("x1580",new int[]{32,2,1});
 TABLES.put("x15C0",new int[]{32,2,1});
 TABLES.put("x1600",new int[]{32,2,1});
 TABLES.put("x1640",new int[]{32,2,1});
 TABLES.put("x1680",new int[]{32,2,1});
 TABLES.put("x16C0",new int[]{32,2,1});
 TABLES.put("x1700",new int[]{32,2,1});
 TABLES.put("x1740",new int[]{32,2,1});
 TABLES.put("x1780",new int[]{32,2,1});
 TABLES.put("x17C0",new int[]{32,2,1});
 TABLES.put("x1800",new int[]{32,2,1});
 TABLES.put("x1840",new int[]{32,2,1});
 TABLES.put("x1880",new int[]{32,2,1});
 TABLES.put("x18C0",new int[]{32,2,1});
 TABLES.put("x1900",new int[]{32,2,1});
 TABLES.put("x1940",new int[]{32,2,1});
 TABLES.put("x1980",new int[]{32,2,1});
 TABLES.put("x19C0",new int[]{32,2,1});
 TABLES.put("x2000",new int[]{32,2,1});
 TABLES.put("x2040",new int[]{32,2,1});
 TABLES.put("x2080",new int[]{32,2,1});
 TABLES.put("x20C0",new int[]{32,2,1});
 TABLES.put("x2100",new int[]{32,2,1});
 TABLES.put("x2140",new int[]{32,2,1});
 TABLES.put("x2180",new int[]{32,2,1});
 TABLES.put("x21C0",new int[]{32,2,1});
 TABLES.put("x0680",new int[]{11,2,1,0,1,2,3,4,5,6,7,8,9,10});
 TABLES.put("x06C0",new int[]{16,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15});
 TABLES.put("x0700",new int[]{16,2,1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15});
 TABLES.put("x0740",new int[]{16,2,1});
 TABLES.put("x0780",new int[]{16,2,1});
 TABLES.put("x07C0",new int[]{16,2,1});
 TABLES.put("x8800",new int[]{1,1,1});
 TABLES.put("x0840",new int[]{16,2,1});
 TABLES.put("x0910",new int[]{4,2,1});
 TABLES.put("x8920",new int[]{1,1,1});
 TABLES.put("x0A00",new int[]{8,2,1,0,3,4,5,6,7});
 TABLES.put("x0A10",new int[]{8,2,1,0,1,2,3,4,5,6,7});
 TABLES.put("x0A30",new int[]{3,2,1,0});
 TABLES.put("x0A40",new int[]{3,2,1,0});
 TABLES.put("x0A50",new int[]{3,2,1,0});
 TABLES.put("x0A60",new int[]{8,2,1,0,1,2,3,4,5,6,7});
 TABLES.put("x0B40",new int[]{8,2,1,0,3,4,5,6,7});
 TABLES.put("x0B50",new int[]{24,2,1,1,2,3,4,6,7,8,9,10,11,12,13,14,15,16});
 TABLES.put("x0B80",new int[]{8,2,1});
 TABLES.put("x0A70",new int[]{8,2,1,0,1,2,3,4,5,6,7});
 TABLES.put("x0A80",new int[]{8,2,1,0,1,2,3,4,5,6,7});
 TABLES.put("x0A90",new int[]{1,2,1});
 TABLES.put("x0AA0",new int[]{8,2,1,0,1,2,3,4,5,6,7});
 TABLES.put("x0AB0",new int[]{5,2,1});
 TABLES.put("x0AC0",new int[]{3,2,1});
 TABLES.put("x0AD0",new int[]{3,2,1,0});
 TABLES.put("x0B00",new int[]{3,2,1,0});
 TABLES.put("x0B10",new int[]{3,2,1,0});
 TABLES.put("x0B20",new int[]{3,2,1,0});
 TABLES.put("x0B30",new int[]{4,2,1,0});
 TABLES.put("x0CE0",new int[]{4,2,1});
 TABLES.put("x0CF0",new int[]{4,2,1});
 TABLES.put("x8E00",new int[]{8,1,1});
 TABLES.put("x8E10",new int[]{1,1,1});
 TABLES.put("x8E20",new int[]{2,1,1});
 TABLES.put("x8E30",new int[]{2,1,1});
 TABLES.put("x8EB0",new int[]{4,1,1});
 TABLES.put("x8E40",new int[]{2,1,1});
 TABLES.put("x8EC0",new int[]{4,1,1});
 TABLES.put("x8ED0",new int[]{4,1,1});
 TABLES.put("x8E50",new int[]{2,1,1});
 TABLES.put("x8E60",new int[]{2,1,1});
 TABLES.put("x8E70",new int[]{2,1,1});
 TABLES.put("x8E80",new int[]{2,1,1});
 TABLES.put("x8EA0",new int[]{8,1,1,0,1});
 TABLES.put("x8E90",new int[]{8,1,1});
 TABLES.put("x0CA0",new int[]{8,2,0});
 }
 public static boolean writable(String table,int index){int[] s=TABLES.get(table);if(s==null)return false;for(int i=3;i<s.length;i++)if(s[i]==index)return true;return false;}
 public static void validate(String table,int index,int value,org.json.JSONObject map)throws Exception{ if(!writable(table,index))throw new Exception("Campo de inspeção");
 if(table.equals("x0240")){if(index>=map.getJSONArray("x8200").getInt(0)||false||value<0||value>2000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0280")){if(index>=map.getJSONArray("x8200").getInt(0)||false||value<0||value>2000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x82C0")){if(index>=map.getJSONArray("x8200").getInt(0)||false||value<0||value>24)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0580")){if(index>=map.getJSONArray("x8200").getInt(0)||false||value<-600||value>600)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0600")){if(index>=map.getJSONArray("x8200").getInt(0)||false||value<-600||value>600)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0300")){if(index>=11||index==0||index==10||value<-500||value>1500)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0320")){if(index>=11||index==0||index==10||value<-500||value>1500)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0340")){if(index>=11||index==0||index==10||value<-500||value>1500)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0680")){if(index>=11||index==0||index==10||value<-500||value>1500)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0380")){if(index>=map.getJSONArray("x8800").getInt(0)||false||value<-5000||value>5000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x1380")){if(index>=7||false||value<-1000||value>1000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0940")){if(index>=map.getJSONArray("x8800").getInt(0)||false||value<-1000||value>1000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0D40")){if(index>=map.getJSONArray("x8800").getInt(0)||false||value<-300||value>300)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x03C0")){if(index>=map.getJSONArray("x8800").getInt(0)||false||value<-5000||value>5000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0440")){if(index>=6||false||value<-5000||value>5000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0460")){if(index>=6||false||value<-5000||value>5000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x06C0")){if(index>=map.getJSONArray("x8800").getInt(0)||false||value<-5000||value>5000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0700")){if(index>=map.getJSONArray("x8800").getInt(0)||false||value<-4000||value>4000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0400")){if(index>=map.getJSONArray("x8800").getInt(0)||false||value<-1000||value>1000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0420")){if(index>=6||false||value<-1000||value>1000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0A60")){if(index>=7||false||value<-10000||value>10000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0A80")){if(index>=7||false||value<-10000||value>10000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0AA0")){if(index>=6||false||value<0||value>3000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0A70")){if(index>=7||false||value<-10000||value>10000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.equals("x0A10")){if(index>=8||false||value<-2000||value>2000)throw new Exception("Fora dos pontos ativos/faixa do app");}
 if(table.compareTo("x1000")>=0&&table.compareTo("x1200")<=0&&TABLES.get(table).length>3){org.json.JSONArray m=map.getJSONArray("x1000");if(m.getInt(0)==1&&m.getInt(1)==2&&m.getInt(2)==3&&m.getInt(3)==4)throw new Exception("Matriz derivada não é gravável");if(index>=map.getJSONArray("x8200").getInt(0)||value<0||value>2000)throw new Exception("Célula fora da faixa");}
 if(table.equals("x0B00")&&index==0){org.json.JSONArray a=map.getJSONArray(table);int lo=a.getInt(1),hi=a.getInt(2);if(lo<=hi&&(value<lo||value>hi))throw new Exception("Limites da central");}
 if(table.equals("x0B10")&&index==0){org.json.JSONArray a=map.getJSONArray(table);int lo=a.getInt(1),hi=a.getInt(2);if(lo<=hi&&(value<lo||value>hi))throw new Exception("Limites da central");}
 if(table.equals("x0B20")&&index==0){org.json.JSONArray a=map.getJSONArray(table);int lo=a.getInt(1),hi=a.getInt(2);if(lo<=hi&&(value<lo||value>hi))throw new Exception("Limites da central");}
 if(table.equals("x0A30")&&index==0){org.json.JSONArray a=map.getJSONArray(table);int lo=a.getInt(1),hi=a.getInt(2);if(lo<=hi&&(value<lo||value>hi))throw new Exception("Limites da central");}
 if(table.equals("x0A40")&&index==0){org.json.JSONArray a=map.getJSONArray(table);int lo=a.getInt(1),hi=a.getInt(2);if(lo<=hi&&(value<lo||value>hi))throw new Exception("Limites da central");}
 if(table.equals("x0A50")&&index==0){org.json.JSONArray a=map.getJSONArray(table);int lo=a.getInt(1),hi=a.getInt(2);if(lo<=hi&&(value<lo||value>hi))throw new Exception("Limites da central");}
 if(table.equals("x0A00")&&index==0){org.json.JSONArray a=map.getJSONArray(table);int lo=a.getInt(1),hi=a.getInt(2);if(lo<=hi&&(value<lo||value>hi))throw new Exception("Limites da central");}
 if(table.equals("x0A00")&&index==3&&(value!=0&&value!=1&&value!=2&&value!=3))throw new Exception("Opção inválida");
 if(table.equals("x0B40")&&index==3&&(value!=0&&value!=1&&value!=2&&value!=3))throw new Exception("Opção inválida");
 if(table.equals("x3000")&&index==0&&(value!=0&&value!=1&&value!=2&&value!=3&&value!=4))throw new Exception("Opção inválida");
 if(table.equals("x3100")&&index==0&&(value!=0&&value!=1&&value!=2&&value!=3))throw new Exception("Opção inválida");
 }
}
