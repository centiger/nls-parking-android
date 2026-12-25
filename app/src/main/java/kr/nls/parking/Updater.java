package kr.nls.parking;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.provider.Settings;
import androidx.core.content.FileProvider;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.*;

final class Updater {
    static final String REPO="https://github.com/centiger/nls-parking-android";
    static final String API="https://api.github.com/repos/centiger/nls-parking-android/releases/latest";
    static final Pattern APK=Pattern.compile("NLS-Android-([0-9]+)\\.apk");
    // These fields are only read/written on the activity UI thread.
    private static Check pending;
    private static boolean downloading;
    private static class Check {
        Activity owner;
        boolean manual, hidden;
        ProgressDialog progress;
        Check(Activity owner){this.owner=owner;}
    }
    private static boolean alive(Activity a){return a!=null&&!a.isFinishing()&&!a.isDestroyed();}
    private static void closeProgress(Check request){
        ProgressDialog p=request.progress;
        request.progress=null;
        if(p!=null){try{p.dismiss();}catch(Exception ignored){}}
    }
    private static void showProgress(Check request){
        if(!alive(request.owner))return;
        if(request.progress!=null&&request.progress.isShowing())return;
        ProgressDialog p=new ProgressDialog(request.owner);
        p.setTitle("앱 업데이트");
        p.setMessage("최신 버전을 확인하고 있습니다…");
        p.setIndeterminate(true);
        p.setCancelable(true);
        p.setCanceledOnTouchOutside(false);
        p.setOnCancelListener(d->{request.progress=null;request.manual=false;request.hidden=true;});
        request.progress=p;
        p.show();
    }
    static void check(Activity a,boolean manual){
        if(!alive(a))return;
        if(downloading){
            if(manual)android.widget.Toast.makeText(a,"업데이트 다운로드 중입니다.",android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        if(pending!=null){
            // A manual click upgrades a startup check rather than being ignored.
            if(pending.owner!=a){closeProgress(pending);pending.owner=a;}
            if(manual){pending.manual=true;pending.hidden=false;showProgress(pending);}
            return;
        }
        Check request=new Check(a);
        pending=request;
        request.manual=manual;
        if(manual)showProgress(request);
        new Thread(()->{
            String error=null,tag="",url=null;
            int code=0;
            try{
                HttpURLConnection c=open(API);
                JSONObject j;
                try{
                    int status=c.getResponseCode();
                    if(status!=200){
                        if(status==404)throw new IOException("릴리스 조회 권한 또는 공개 여부를 확인하세요 (HTTP 404).");
                        if(status==403||status==429)throw new IOException("GitHub 조회 제한 또는 접근 권한 오류 (HTTP "+status+").");
                        throw new IOException("GitHub 응답 오류 (HTTP "+status+").");
                    }
                    try(InputStream in=c.getInputStream()){
                        ByteArrayOutputStream b=new ByteArrayOutputStream();
                        byte[] buf=new byte[8192];int n;
                        while((n=in.read(buf))!=-1){if(b.size()+n>2_000_000)throw new IOException("릴리스 응답이 너무 큽니다.");b.write(buf,0,n);}
                        j=new JSONObject(new String(b.toByteArray(),StandardCharsets.UTF_8));
                    }
                }finally{c.disconnect();}
                JSONArray assets=j.optJSONArray("assets");
                if(assets!=null)for(int i=0;i<assets.length();i++){
                    JSONObject x=assets.optJSONObject(i);
                    if(x==null)continue;
                    Matcher m=APK.matcher(x.optString("name"));
                    if(!m.matches())continue;
                    try{
                        int n=Integer.parseInt(m.group(1));
                        String link=x.optString("browser_download_url");
                        if(n>code&&link.startsWith(REPO+"/releases/download/")){code=n;url=link;}
                    }catch(NumberFormatException ignored){}
                }
                tag=j.optString("tag_name");
                if(url==null)error="배포된 설치 파일(APK)을 찾지 못했습니다.";
            }catch(Exception e){
                if(e instanceof java.net.SocketTimeoutException)error="GitHub 연결 시간이 초과되었습니다. 인터넷 연결을 확인하세요.";
                else error=e.getMessage()!=null?e.getMessage():"인터넷 연결 또는 GitHub 상태를 확인하세요.";
            }
            final String resultError=error,resultTag=tag,resultUrl=url;
            final int resultCode=code;
            // Route result to the latest Activity and the most recent manual request.
            new android.os.Handler(android.os.Looper.getMainLooper()).post(()->finishCheck(request,resultError,resultTag,resultUrl,resultCode));
        },"nls-update-check").start();
    }
    private static void finishCheck(Check request,String error,String tag,String link,int next){
        if(pending!=request)return;
        pending=null;
        closeProgress(request);
        Activity a=request.owner;
        if(!alive(a)||request.hidden)return;
        if(error!=null){if(request.manual)checkError(a,error);return;}
        try{
            PackageInfo installed=a.getPackageManager().getPackageInfo(a.getPackageName(),0);
            if(next<=installed.versionCode){
                if(request.manual)new AlertDialog.Builder(a)
                    .setTitle("최신 버전 확인 완료")
                    .setMessage("현재 설치: v"+installed.versionName+" ("+installed.versionCode+")\nGitHub 최신: "+tag+" ("+next+")\n\n"+(next==installed.versionCode?"이미 최신 버전입니다.":"설치된 버전이 배포 버전보다 새 버전입니다."))
                    .setPositiveButton("확인",null).setNeutralButton("릴리스 보기",(d,w)->openReleases(a)).show();
                return;
            }
            new AlertDialog.Builder(a)
                .setTitle("새 업데이트 "+tag)
                .setMessage("현재 설치: v"+installed.versionName+"\n최신 버전: "+tag+"\n\n무전 사용을 마친 후 업데이트하세요. 설치 승인이 필요합니다.")
                .setNegativeButton("나중에",null)
                .setPositiveButton("다운로드 및 설치",(d,w)->download(a,link,next)).show();
        }catch(Exception e){if(request.manual)checkError(a,"설치된 앱 버전을 확인하지 못했습니다.");}
    }
    static HttpURLConnection open(String url)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(10000);c.setReadTimeout(15000);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent","NLS-Parking-Android");
        if(url.equals(API)){
            c.setRequestProperty("Accept","application/vnd.github+json");
            c.setRequestProperty("Cache-Control","no-cache");
        }
        return c;
    }
    private static void openReleases(Activity a){
        try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(REPO+"/releases")));}
        catch(Exception e){notice(a,"브라우저에서 GitHub 릴리스 페이지를 열어 주세요.");}
    }
    private static void checkError(Activity a,String error){
        if(!alive(a))return;
        new AlertDialog.Builder(a).setTitle("업데이트 확인 실패")
            .setMessage(error+"\n\n릴리스 페이지에서 설치 파일을 직접 확인할 수 있습니다.")
            .setPositiveButton("릴리스 열기",(d,w)->openReleases(a))
            .setNeutralButton("다시 확인",(d,w)->check(a,true)).setNegativeButton("닫기",null).show();
    }
    static void notice(Activity a,String s){
        if(alive(a))new AlertDialog.Builder(a).setMessage(s).setPositiveButton("확인",null).show();
    }
    static void download(Activity a,String url,int version){
        if(downloading){notice(a,"이미 다운로드 중입니다.");return;}
        if(url==null||!url.startsWith(REPO+"/releases/download/")){notice(a,"잘못된 다운로드 주소입니다.");return;}
        if(!a.getPackageManager().canRequestPackageInstalls()){
            new AlertDialog.Builder(a).setMessage("이 앱의 알 수 없는 앱 설치를 허용한 뒤 업데이트 버튼을 다시 눌러 주세요.")
                .setPositiveButton("설정",(d,w)->a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName()))))
                .setNegativeButton("취소",null).show();
            return;
        }
        downloading=true;
        ProgressDialog p=new ProgressDialog(a);
        p.setTitle("앱 업데이트");p.setMessage("업데이트 다운로드 중…");p.setCancelable(false);p.show();
        new Thread(()->{
            try{
                File dir=new File(a.getCacheDir(),"updates");dir.mkdirs();
                File f=new File(dir,"nls.apk");
                HttpURLConnection c=open(url);
                try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(f)){
                    byte[] b=new byte[32768];int n;long total=0;
                    while((n=in.read(b))!=-1){total+=n;if(total>100_000_000)throw new IOException("파일 크기 초과");out.write(b,0,n);}
                }finally{c.disconnect();}
                PackageInfo apk=a.getPackageManager().getPackageArchiveInfo(f.getAbsolutePath(),PackageManager.GET_SIGNATURES);
                PackageInfo installed=a.getPackageManager().getPackageInfo(a.getPackageName(),PackageManager.GET_SIGNATURES);
                if(apk==null||!a.getPackageName().equals(apk.packageName)||apk.versionCode!=version||apk.versionCode<=installed.versionCode||apk.signatures==null||installed.signatures==null||!java.util.Arrays.equals(apk.signatures,installed.signatures))throw new IOException("APK 버전 또는 서명 불일치");
                a.runOnUiThread(()->{
                    downloading=false;
                    try{p.dismiss();}catch(Exception ignored){}
                    if(!alive(a))return;
                    try{
                        Intent i=new Intent(Intent.ACTION_VIEW);
                        i.setDataAndType(FileProvider.getUriForFile(a,"kr.nls.parking.updates",f),"application/vnd.android.package-archive");
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);a.startActivity(i);
                    }catch(Exception e){notice(a,"설치 화면 실행 실패: "+e.getMessage());}
                });
            }catch(Exception e){
                a.runOnUiThread(()->{
                    downloading=false;
                    try{p.dismiss();}catch(Exception ignored){}
                    checkError(a,"다운로드 실패: "+e.getMessage());
                });
            }
        },"nls-update-download").start();
    }
}
