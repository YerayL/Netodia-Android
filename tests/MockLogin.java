package io.github.netodia;
import java.io.*;
import java.net.*;
import java.util.*;
import javax.net.ssl.*;
import java.security.cert.Certificate;
import org.json.*;
public class MockLogin {
 static final CloudSession session=new CloudSession();
 static void require(boolean ok) { if(!ok)throw new AssertionError(); }
 static String answer;
 static int http=200;
 static boolean cancelMidRequest;
 static String[] newCookies;
 static class MockConnection extends HttpsURLConnection {
  final ByteArrayOutputStream sent=new ByteArrayOutputStream();
  MockConnection(URL u){super(u);}
  public String getCipherSuite(){return "";}
  public Certificate[] getLocalCertificates(){return null;}
  public Certificate[] getServerCertificates(){return null;}
  public void disconnect(){}
  public void connect(){}
  public boolean usingProxy(){return false;}
  public OutputStream getOutputStream(){return sent;}
  public int getResponseCode()throws IOException{
   String u=url.toExternalForm(), message=sent.toString("UTF-8");
   boolean web=u.startsWith("https://music.163.com/weapi/");
   require(web || u.startsWith("https://interfacepc.music.163.com/eapi/"));
   require(url.getQuery()==null&&"POST".equals(getRequestMethod()));
   require(!getInstanceFollowRedirects()&&!getUseCaches());
   require(message.startsWith("params=")&& !message.contains("placeholder"));
   if(web) require(message.matches("params=.+&encSecKey=[0-9a-f]{256}"));
   if(session.isSignedIn())require(getRequestProperty("Cookie").contains("MUSIC_U=placeholder"));
   if(cancelMidRequest){session.logout();cancelMidRequest=false;}
   return http;
  }
  public Map<String,List<String>> getHeaderFields(){
   return Collections.singletonMap("sEt-CoOkIE",Arrays.asList(newCookies));
  }
  public InputStream getInputStream()throws IOException{
   if(answer==null)throw new AssertionError();
   return new ByteArrayInputStream(answer.getBytes("UTF-8"));
  }
 }
 static void response(String json,String... cookies){answer=json;newCookies=cookies;}
 static String key()throws IOException{
  response("{code:200,unikey:'testonly'}","NMTID=mock","MUSIC_U=premature");
  String k=session.qrKey();
  require(!session.isSignedIn());
  return k;
 }
 public static void main(String[] args)throws Exception {
  URL.setURLStreamHandlerFactory(p->new URLStreamHandler(){
   protected URLConnection openConnection(URL url){return new MockConnection(url);}
  });
  String first=key(); response("{code:800}");
  require(session.qrCheck(first)==800&&!session.isSignedIn());
  try{session.qrCheck(first);throw new AssertionError();}catch(InterruptedIOException expected){}
  String second=key();
  for(int status:new int[]{801,802}){
   response("{code:"+status+"}","MUSIC_U=premature");require(session.qrCheck(second)==status&&!session.isSignedIn());
  }
  response("{code:803}","MUSIC_U=placeholder; HttpOnly; Secure","__csrf=mock");
  require(session.qrCheck(second)==803&&session.isSignedIn());
  response("{code:200,profile:{userId:5000000001,nickname:'demo',avatarUrl:'https://example.org/image.jpg'}}");
  CloudSession.Profile result=session.profile();require(result.userId==5000000001L&&result.nickname.equals("demo")&&result.avatar.isEmpty());
  response("{code:200}","MUSIC_U=placeholder2","__csrf=; Max-Age=0");
  session.eapi("/api/cloudsearch/pc",new JSONObject().put("s","unused"));
  require(session.exportSession().contains("placeholder2")&&!session.exportSession().contains("__csrf"));
  response("{code:301}");
  try{session.profile();throw new AssertionError();}catch(CloudSession.AuthException expected){}
  http=302;
  try{session.profile();throw new AssertionError();}catch(IOException expected){}
  http=200;
  response("{code:200}","MUSIC_U=; Max-Age=0");
  session.revoke();session.logout();require(!session.isSignedIn());
  String third=key();response("{code:803}","MUSIC_U=placeholder");
  cancelMidRequest=true;
  try{session.qrCheck(third);throw new AssertionError();}catch(InterruptedIOException expected){}
  require(!session.isSignedIn());
  System.out.println("Offline mock tests OK: pending, expired, confirmation, profile, rotation, reject redirects, logout, stale poll.");
 }
}
