package com.bh.monitor;
import android.content.Context;
import android.os.Build;
import android.os.StatFs;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;
/** Read-only health snapshot; absent vendor nodes are never inferred. */
public final class DeviceHealthCenter {
 private DeviceHealthCenter(){}
 private static String read(String p){try{BufferedReader r=new BufferedReader(new FileReader(p));try{String s=r.readLine();return s==null?"":s.trim();}finally{r.close();}}catch(Exception e){return "";}}
 private static long mem(String key){try{BufferedReader r=new BufferedReader(new FileReader("/proc/meminfo"));try{String s;while((s=r.readLine())!=null)if(s.startsWith(key+":"))return Long.parseLong(s.trim().split("\\s+")[1]);}finally{r.close();}}catch(Exception ignored){}return -1;}
 private static String mib(long n){return n<0?"N/A":String.format(Locale.US,"%.0f MiB",n/1024.0);}
 private static String uptime(){String s=read("/proc/uptime");try{long n=(long)Double.parseDouble(s.split("\\s+")[0]);return (n/86400)+"d "+((n%86400)/3600)+"h "+((n%3600)/60)+"m";}catch(Exception e){return "N/A";}}
 private static String storage(Context c){try{StatFs s=new StatFs(c.getFilesDir().getAbsolutePath());return String.format(Locale.US,"%.1f / %.1f GiB free",s.getAvailableBytes()/1073741824.0,s.getTotalBytes()/1073741824.0);}catch(Exception e){return "N/A";}}
 private static String psi(){
  try(BufferedReader r=new BufferedReader(new FileReader("/proc/pressure/memory"))){
   String first=r.readLine(),second=r.readLine();
   if(first==null||first.trim().isEmpty())return "N/A";
   return second==null||second.trim().isEmpty()?first.trim():first.trim()+" | "+second.trim();
  }catch(Exception e){return "N/A";}
 }
 private static String battery(){String a=read("/sys/class/power_supply/battery/capacity"),t=read("/sys/class/power_supply/battery/temp"),v=read("/sys/class/power_supply/battery/voltage_now"),i=read("/sys/class/power_supply/battery/current_now");if(a.length()+t.length()+v.length()+i.length()==0)return "sysfs unavailable";return "SOC "+(a.length()>0?a+"%":"N/A")+", temp "+(t.length()>0?t+" raw":"N/A")+", voltage "+(v.length()>0?v+" uV":"N/A")+", current "+(i.length()>0?i+" uA":"N/A");}
 private static String thermal(){File[] z=new File("/sys/class/thermal").listFiles();if(z==null)return "N/A";double max=-999;String name="";int count=0;for(File f:z){if(!f.getName().startsWith("thermal_zone"))continue;String s=read(new File(f,"temp").getPath());try{double v=Double.parseDouble(s);if(v>1000)v/=1000.0;if(v>max){max=v;name=read(new File(f,"type").getPath());}count++;}catch(Exception ignored){}}return count==0?"N/A":String.format(Locale.US,"max %.1f C (%s), %d zones",max,name,count);}
 private static JSONObject collect(Context c,boolean root,String uid){JSONObject o=new JSONObject();JSONArray f=new JSONArray();int sources=0;try{long total=mem("MemTotal"),avail=mem("MemAvailable");if(total>=0)sources++;if(avail>=0)sources++;String ram=mib(avail)+" available / "+mib(total)+" total",st=storage(c),bt=battery(),th=thermal(),p=psi();if(!"N/A".equals(st))sources++;if(!bt.contains("unavailable"))sources++;if(!"N/A".equals(th))sources++;if(!"N/A".equals(p))sources++;if(total>0&&avail>=0&&avail*100/total<8)f.put("Available RAM is below 8% of MemTotal.");String temp=read("/sys/class/power_supply/battery/temp");try{double t=Double.parseDouble(temp);if(t>=450)f.put("Reported battery temperature is at or above 45 C; reduce load and cool the device.");}catch(Exception ignored){}
 o.put("device",Build.DEVICE);o.put("model",Build.MODEL);o.put("android",Build.VERSION.RELEASE);o.put("sdk",Build.VERSION.SDK_INT);o.put("kernel",System.getProperty("os.version","N/A"));o.put("abi",Build.SUPPORTED_ABIS.length>0?Build.SUPPORTED_ABIS[0]:"N/A");o.put("uptime",uptime());o.put("root",root);o.put("uid",uid==null?"":uid);o.put("ram",ram);o.put("psi",p);o.put("storage",st);o.put("battery",bt);o.put("thermal",th);o.put("findings",f);o.put("findingCount",f.length());o.put("sourcesRead",sources);o.put("generatedAt",System.currentTimeMillis());}catch(Exception e){try{o.put("error",e.toString());}catch(Exception ignored){}}return o;}
 public static String scan(Context c,boolean root,String uid){return collect(c,root,uid).toString();}
 public static String report(Context c,boolean root,String uid){JSONObject d=collect(c,root,uid);String[] keys={"device","model","android","sdk","kernel","abi","uptime","root","uid","ram","psi","storage","battery","thermal","sourcesRead"};StringBuilder b=new StringBuilder("BATTERY MONITOR PRO - DEVICE HEALTH REPORT\n");b.append("Generated: ").append(d.optLong("generatedAt")).append("\n");for(String k:keys)b.append(k.toUpperCase(Locale.US)).append(": ").append(d.optString(k,"N/A")).append("\n");b.append("\nFINDINGS:\n");JSONArray a=d.optJSONArray("findings");if(a==null||a.length()==0)b.append("- No threshold findings; this does not certify hardware health.\n");else for(int i=0;i<a.length();i++)b.append("- ").append(a.optString(i)).append("\n");b.append("Read-only report; no system settings changed.\n");return b.toString();}
}