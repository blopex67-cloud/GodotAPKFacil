package com.zapia.godotapk;

import android.app.*;
import android.os.*;
import android.content.*;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    // GitHub OAuth App public client ID; set this during release configuration.
    private static final String OAUTH_CLIENT_ID = "REPLACE_WITH_GITHUB_OAUTH_CLIENT_ID";
    private static final String WORKFLOW_FILE = "convert.yml";
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView status, selected, auth;
    private Button convertButton;
    private Uri zipUri;
    private volatile String token;
    private final int blue=Color.rgb(100,120,255), pale=Color.rgb(220,225,244);
    private android.content.SharedPreferences prefs(){ return getSharedPreferences("github-session",MODE_PRIVATE); }

    @Override public void onCreate(Bundle state){ super.onCreate(state); token=prefs().getString("token",null); buildUi(); }
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private Button button(String text,int color){Button b=new Button(this);b.setText(text);b.setTextColor(Color.WHITE);b.setAllCaps(false);b.setTextSize(16);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(54));lp.setMargins(0,dp(8),0,dp(8));b.setLayoutParams(lp);return b;}
    private void buildUi(){
        ScrollView scroll=new ScrollView(this); LinearLayout root=new LinearLayout(this); root.setOrientation(1); root.setPadding(dp(24),dp(35),dp(24),dp(24)); root.setBackgroundColor(Color.rgb(17,21,34)); scroll.addView(root);
        TextView title=new TextView(this); title.setText("Godot APK Fácil"); title.setTextSize(30); title.setTypeface(null,Typeface.BOLD); title.setTextColor(Color.WHITE); root.addView(title);
        TextView subtitle=new TextView(this); subtitle.setText("Elige el ZIP, espera la compilación y descarga el APK."); subtitle.setTextColor(pale); subtitle.setTextSize(16); subtitle.setPadding(0,dp(8),0,dp(20)); root.addView(subtitle);
        auth=new TextView(this); auth.setText(token==null?"Conecta tu cuenta de GitHub para autorizar la compilación.":"GitHub conectado"); auth.setTextColor(Color.rgb(180,190,255)); auth.setTextSize(14); auth.setPadding(0,0,0,dp(14)); root.addView(auth);
        Button connect=button(token==null?"Conectar GitHub":"Volver a conectar",blue); root.addView(connect); connect.setOnClickListener(v->startDeviceFlow());
        Button choose=button("Elegir ZIP del proyecto",Color.rgb(42,51,76)); root.addView(choose); choose.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("application/zip");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,77);});
        selected=new TextView(this); selected.setText("Ningún ZIP seleccionado"); selected.setTextColor(pale); selected.setPadding(0,dp(12),0,dp(12)); root.addView(selected);
        convertButton=button("Generar APK",blue); root.addView(convertButton); convertButton.setOnClickListener(v->startConversion());
        status=new TextView(this); status.setTextColor(Color.WHITE); status.setTextSize(16); status.setPadding(0,dp(22),0,dp(10)); root.addView(status);
        TextView privacy=new TextView(this); privacy.setText("Importante: se crea un repositorio público de trabajo en tu GitHub. Mientras compila, cualquiera puede descargar el ZIP; al terminar, se borra el ZIP. El APK queda público mediante un enlace temporal y se elimina automáticamente pasados unos 10 minutos (la limpieza puede retrasarse por GitHub Actions). No subas proyectos privados o sensibles."); privacy.setTextColor(Color.rgb(170,177,198)); privacy.setTextSize(13); privacy.setPadding(0,dp(24),0,0); root.addView(privacy);
        setContentView(scroll);
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){super.onActivityResult(requestCode,resultCode,data);if(requestCode==77&&resultCode==RESULT_OK&&data!=null){zipUri=data.getData();try{getContentResolver().takePersistableUriPermission(zipUri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){} selected.setText(zipUri.getLastPathSegment());}}
    private void setStatus(String s){main.post(()->status.setText(s));}

    private void startDeviceFlow(){
        if(OAUTH_CLIENT_ID.startsWith("REPLACE")){new AlertDialog.Builder(this).setTitle("Falta configurar GitHub").setMessage("La app requiere un OAuth App de GitHub con Device Flow habilitado. Su identificador público se configura al preparar la versión final.").setPositiveButton("Entendido",null).show();return;}
        setStatus("Solicitando código de autorización…"); io.execute(()->{try{
            JSONObject d=postForm("https://github.com/login/device/code","client_id="+enc(OAUTH_CLIENT_ID)+"&scope="+enc("public_repo workflow"));
            String code=d.getString("user_code"),device=d.getString("device_code"),url=d.optString("verification_uri","https://github.com/login/device");
            main.post(()->new AlertDialog.Builder(this).setTitle("Autoriza la aplicación").setMessage("Entra a GitHub e ingresa este código:\n\n"+code).setPositiveButton("Abrir GitHub",(x,w)->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)))).setNegativeButton("Ya lo hice",null).show());
            int wait=d.optInt("interval",5);while(true){Thread.sleep(wait*1000L);JSONObject t=postForm("https://github.com/login/oauth/access_token","client_id="+enc(OAUTH_CLIENT_ID)+"&device_code="+enc(device)+"&grant_type="+enc("urn:ietf:params:oauth:grant-type:device_code"));if(t.has("access_token")){token=t.getString("access_token");prefs().edit().putString("token",token).apply();setStatus("GitHub autorizado. Ya puedes elegir tu ZIP.");main.post(()->auth.setText("GitHub conectado"));return;}String err=t.optString("error");if("authorization_pending".equals(err))continue;if("slow_down".equals(err)){wait+=5;continue;}throw new Exception("GitHub OAuth: "+err);}
        }catch(Exception e){setStatus("No se pudo conectar: "+e.getMessage());}});
    }

    private void startConversion(){
        if(token==null){setStatus("Primero conecta GitHub.");return;} if(zipUri==null){setStatus("Elige el ZIP de tu proyecto Godot.");return;}
        convertButton.setEnabled(false);setStatus("Preparando el espacio de trabajo en GitHub…");
        io.execute(()->{try{
            String owner=ensureRepo();String branch=prefs().getString("branch","main");
            String tag="godot-job-"+UUID.randomUUID().toString().replace("-","").substring(0,20);
            JSONObject release=apiJson("POST","/repos/"+owner+"/godot-apk-builder/releases",new JSONObject().put("tag_name",tag).put("name","Godot APK temporal "+tag).put("body","ZIP y APK temporales. El enlace caduca automáticamente.").put("draft",false).put("prerelease",true).put("target_commitish",branch));
            setStatus("Subiendo el ZIP al enlace público temporal…");String upload=release.getString("upload_url").replace("{?name,label}","")+"?name=project.zip";uploadAsset(upload,zipUri,"application/zip");
            JSONObject dispatch=new JSONObject().put("ref",branch).put("inputs",new JSONObject().put("release_tag",tag));apiJson("POST","/repos/"+owner+"/godot-apk-builder/actions/workflows/"+WORKFLOW_FILE+"/dispatches",dispatch);
            setStatus("GitHub Actions está compilando. Puedes dejar la app abierta mientras esperamos…");long start=System.currentTimeMillis();
            while(System.currentTimeMillis()-start<35*60*1000L){Thread.sleep(12000);JSONObject fresh=apiJson("GET","/repos/"+owner+"/godot-apk-builder/releases/tags/"+tag,null);JSONArray assets=fresh.optJSONArray("assets");if(assets!=null){for(int i=0;i<assets.length();i++){JSONObject a=assets.getJSONObject(i);if("project.apk".equals(a.optString("name"))){showDownload(a.getString("browser_download_url"));return;}}}}
            throw new Exception("La compilación tardó demasiado o falló. Revisa GitHub Actions en tu repositorio.");
        }catch(Exception e){setStatus("No se completó: "+e.getMessage());}finally{main.post(()->convertButton.setEnabled(true));}});
    }
    private void showDownload(String url){main.post(()->{status.setText("APK listo. El enlace público se elimina automáticamente en unos 10 minutos.");Button dl=button("Descargar APK",blue);ViewGroup parent=(ViewGroup)status.getParent();int pos=parent.indexOfChild(status);parent.addView(dl,pos+1);dl.setOnClickListener(v->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url))));});}

    private String ensureRepo() throws Exception {
        JSONObject me=apiJson("GET","/user",null);String owner=me.getString("login");JSONObject repo;
        try{repo=apiJson("GET","/repos/"+owner+"/godot-apk-builder",null);}catch(Exception ex){repo=apiJson("POST","/user/repos",new JSONObject().put("name","godot-apk-builder").put("description","Espacio público temporal para convertir proyectos Godot a APK").put("private",false).put("auto_init",true));}
        String branch=repo.optString("default_branch","main");prefs().edit().putString("branch",branch).putString("repo",owner+"/godot-apk-builder").apply();
        try{JSONObject existing=apiJson("GET","/repos/"+owner+"/godot-apk-builder/contents/.github/workflows/"+WORKFLOW_FILE,null);if(existing.has("sha"))return owner;}catch(Exception ignored){}
        String workflow;try(InputStream in=getAssets().open(WORKFLOW_FILE)){workflow=read(in);}
        JSONObject file=new JSONObject().put("message","Agrega flujo de conversión Godot a APK").put("content",android.util.Base64.encodeToString(workflow.getBytes("UTF-8"),android.util.Base64.NO_WRAP)).put("branch",branch);
        apiJson("PUT","/repos/"+owner+"/godot-apk-builder/contents/.github/workflows/"+WORKFLOW_FILE,file);return owner;
    }
    private JSONObject apiJson(String method,String path,JSONObject body) throws Exception{return requestJson("https://api.github.com"+path,method,body,token);}
    private JSONObject requestJson(String url,String method,JSONObject body,String bearer) throws Exception{HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();c.setRequestMethod(method);c.setConnectTimeout(20000);c.setReadTimeout(30000);c.setRequestProperty("Accept","application/vnd.github+json");c.setRequestProperty("X-GitHub-Api-Version","2022-11-28");if(bearer!=null)c.setRequestProperty("Authorization","Bearer "+bearer);if(body!=null){c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");try(OutputStream o=c.getOutputStream()){o.write(body.toString().getBytes("UTF-8"));}}int code=c.getResponseCode();InputStream in=code<400?c.getInputStream():c.getErrorStream();String text=read(in);if(code<200||code>=300)throw new Exception("GitHub API "+code+": "+text);return text.isEmpty()?new JSONObject():new JSONObject(text);}
    private JSONObject postForm(String url,String data) throws Exception{HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Accept","application/json");c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");try(OutputStream o=c.getOutputStream()){o.write(data.getBytes("UTF-8"));}return new JSONObject(read(c.getInputStream()));}
    private void uploadAsset(String url,Uri uri,String type) throws Exception{HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();c.setRequestMethod("POST");c.setDoOutput(true);c.setConnectTimeout(30000);c.setReadTimeout(180000);c.setRequestProperty("Authorization","Bearer "+token);c.setRequestProperty("Accept","application/vnd.github+json");c.setRequestProperty("Content-Type",type);try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=c.getOutputStream()){byte[] b=new byte[1024*1024];int n;while((n=in.read(b))>0)out.write(b,0,n);}int code=c.getResponseCode();if(code<200||code>=300)throw new Exception("Error subiendo ZIP: HTTP "+code+" "+read(c.getErrorStream()));}
    private String read(InputStream in) throws Exception{if(in==null)return "";ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] x=new byte[8192];int n;while((n=in.read(x))>0)b.write(x,0,n);return b.toString("UTF-8");}
    private String enc(String s) throws Exception{return URLEncoder.encode(s,"UTF-8");}
}
