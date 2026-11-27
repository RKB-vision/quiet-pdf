package app.quietpdf;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.*;
import android.print.*;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public final class ReaderActivity extends Activity {
    static final int BG=0xff171619, PANEL=0xff28262c, INK=0xfffff7f7, MUTED=0xffccc3c8, ACCENT=0xffff9ca5, RED=0xffbd2336;
    final ExecutorService io=Executors.newSingleThreadExecutor();
    final ExecutorService printing=Executors.newSingleThreadExecutor();
    final ArrayList<Recent> recents=new ArrayList<>();
    final ArrayList<Recent> favorites=new ArrayList<>();
    android.content.SharedPreferences prefs;
    LinearLayout root, header, footer, bottom, matches;
    TextView counter, bookmark, prev, next, matchLabel;
    SeekBar scrubber;
    Uri copySource;
    boolean copySample, dragging, sepia, vertical, volume;
    long bytes=-1;
    PageView view;
    Uri uri;
    String name;
    boolean demo, night, width, full, persist, locked;
    boolean opening;
    int page, count, rotation;
    volatile int document, render, findTask, thumbTask;
    // Renderer and its temporary file are owned exclusively by the IO worker.
    PdfRenderer pdf;
    File temporary;
    final android.util.LruCache<Integer,RenderedPage> nearby=new android.util.LruCache<Integer,RenderedPage>(24*1024*1024){
        @Override protected int sizeOf(Integer index,RenderedPage p){return p.bitmap.getAllocationByteCount();}
    };
    String query="";
    List<Hit> hits=new ArrayList<>();
    int result=-1;

    static class Recent {
        String uri, name; int page;
        Recent(String u,String n,int p){uri=u;name=n;page=p;}
    }
    static class Hit {
        final int page; final List<RectF> bounds;
        Hit(int p,List<RectF> b){page=p;bounds=b;}
    }
    static class RenderedPage {
        final Bitmap bitmap;final int width,height;
        RenderedPage(Bitmap b,int w,int h){bitmap=b;width=w;height=h;}
    }

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=getSharedPreferences("reader",MODE_PRIVATE);
        night=prefs.getBoolean("night",false); width=prefs.getBoolean("width",false);
        sepia=prefs.getBoolean("sepia",false);vertical=prefs.getBoolean("vertical",false);volume=prefs.getBoolean("volume",false);
        loadLibrary("recent",recents);loadLibrary("favorites",favorites);
        if(state!=null){copySource=state.getParcelable("copySource");copySample=state.getBoolean("copySample");}
        home();
        if(state!=null && state.getBoolean("sample")) open(null,true,false,state.getInt("page"),null);
        else if(state!=null && state.getString("uri")!=null) open(Uri.parse(state.getString("uri")),false,state.getBoolean("persist"),state.getInt("page"),null);
        else receive(getIntent());
    }
    @Override public void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putParcelable("copySource",copySource);out.putBoolean("copySample",copySample);
        if(count>0){out.putBoolean("sample",demo);out.putString("uri",uri==null?null:uri.toString());out.putInt("page",page);out.putBoolean("persist",persist);}
    }
    @Override public void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);receive(i);}
    void receive(Intent i){
        Uri u=null;
        if(Intent.ACTION_VIEW.equals(i.getAction())) u=i.getData();
        if(Intent.ACTION_SEND.equals(i.getAction())) { Object extra=i.getParcelableExtra(Intent.EXTRA_STREAM); if(extra instanceof Uri)u=(Uri)extra; }
        if(u!=null && "content".equals(u.getScheme())) open(u,false,grant(u,i.getFlags()),-1,null);
    }
    boolean grant(Uri u,int flags){
        try {if((flags&Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)!=0)getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(SecurityException ignored){}
        for(UriPermission p:getContentResolver().getPersistedUriPermissions()) if(p.isReadPermission()&&u.equals(p.getUri()))return true;
        return false;
    }
    int d(float n){return Math.round(getResources().getDisplayMetrics().density*n);}
    TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
    GradientDrawable box(int color,int radius){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(d(radius));return g;}
    TextView button(String s,String desc,boolean accent,Runnable action){
        TextView t=text(s,14,INK); t.setTypeface(null,Typeface.BOLD);t.setGravity(Gravity.CENTER);
        t.setPadding(d(11),0,d(11),0);t.setMinimumHeight(d(48));t.setMinWidth(d(48));
        t.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x44ffffff),box(accent?RED:PANEL,12),null));
        if(desc!=null)t.setContentDescription(desc); t.setFocusable(true);t.setOnClickListener(v->action.run());
        t.setAccessibilityDelegate(new View.AccessibilityDelegate(){@Override public void onInitializeAccessibilityNodeInfo(View v,android.view.accessibility.AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(v,info);info.setClassName("android.widget.Button");}});
        return t;
    }
    LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    void addGap(LinearLayout l,int dp){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,d(dp)));}
    void addControl(LinearLayout l,View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.setMarginStart(d(5));l.addView(v,p);}
    void frame(){
        root=column();root.setBackgroundColor(BG);setContentView(root);
        root.setOnApplyWindowInsetsListener((v,in)->{
            if(Build.VERSION.SDK_INT>=30){android.graphics.Insets bars=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());v.setPadding(bars.left,bars.top,bars.right,bars.bottom);}
            else v.setPadding(0,0,0,0);
            return in;
        });root.requestApplyInsets();
    }
    void home(){
        setFull(false);frame();view=null;header=footer=bottom=matches=null;
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);root.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
        LinearLayout body=column();body.setPadding(d(22),d(24),d(22),d(24));scroll.addView(body);
        LinearLayout hero=column();hero.setPadding(d(20),d(18),d(20),d(20));hero.setBackground(box(0xff292128,24));body.addView(hero,new LinearLayout.LayoutParams(-1,-2));
        ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.logo);logo.setBackground(box(Color.WHITE,12));hero.addView(logo,new LinearLayout.LayoutParams(d(48),d(48)));addGap(hero,12);
        TextView tag=text("OFFLINE PDF READER",11,ACCENT);tag.setLetterSpacing(.16f);hero.addView(tag);addGap(hero,4);
        TextView h=text("Quiet PDF",34,INK);h.setTypeface(null,Typeface.BOLD);hero.addView(h);
        addGap(hero,4);hero.addView(text("Read your documents without ads, accounts, or distractions.",15,MUTED));
        addGap(hero,18);hero.addView(button("Open a PDF",null,true,this::pick),new LinearLayout.LayoutParams(-1,d(50)));
        addGap(hero,8);hero.addView(button("Try the sample PDF",null,false,()->open(null,true,false,-1,null)),new LinearLayout.LayoutParams(-1,d(48)));
        if(!favorites.isEmpty()){
            addGap(body,22);TextView f=text("Favorites",19,INK);f.setTypeface(null,Typeface.BOLD);body.addView(f);addGap(body,8);
            for(Recent r:favorites)libraryRow(body,r,true);
        }
        addGap(body,24);LinearLayout bar=row();TextView rt=text("Recent documents",19,INK);rt.setTypeface(null,Typeface.BOLD);bar.addView(rt,new LinearLayout.LayoutParams(0,-2,1));
        if(!recents.isEmpty())addControl(bar,button("Clear", "Clear recent documents",false,()->new AlertDialog.Builder(this).setMessage("Clear your recent list and reading positions? Bookmarks are kept.").setNegativeButton("Cancel",null).setPositiveButton("Clear",(a,b)->{recents.clear();saveRecents();home();}).show()));
        body.addView(bar,new LinearLayout.LayoutParams(-1,-2));addGap(body,8);
        if(recents.isEmpty())body.addView(text("PDFs opened through the file picker will appear here.",14,MUTED));
        for(Recent r:recents)libraryRow(body,r,false);
    }
    void libraryRow(LinearLayout body,Recent r,boolean favorite){
        TextView item=button(r.name+"\nResume on page "+(r.page+1),null,false,()->open(Uri.parse(r.uri),false,true,r.page,null));
        item.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);item.setPadding(d(14),d(9),d(14),d(9));item.setMaxLines(2);item.setEllipsize(TextUtils.TruncateAt.END);
        item.setOnLongClickListener(v->{new AlertDialog.Builder(this).setMessage(favorite?"Remove this PDF from favorites?":"Remove this PDF from the recent list?").setNegativeButton("Cancel",null).setPositiveButton("Remove",(a,b)->{if(favorite){favorites.remove(r);saveLibrary("favorites",favorites);}else{recents.remove(r);saveRecents();}home();}).show();return true;});
        body.addView(item,new LinearLayout.LayoutParams(-1,-2));addGap(body,7);
    }
    void pick(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf");try{startActivityForResult(i,1);}catch(ActivityNotFoundException e){toast("No Android file picker is available.");}}
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        Uri u=result==RESULT_OK&&data!=null?data.getData():null;
        if(req==2){Uri source=copySource;boolean sample=copySample;copySource=null;copySample=false;if(u!=null&&"content".equals(u.getScheme())&&(source!=null||sample))writeCopy(source,sample,u);}
        if(req==1&&u!=null&&"content".equals(u.getScheme()))open(u,false,grant(u,data.getFlags()),-1,null);
    }

    void open(Uri u,boolean sample,boolean saved,int start,String password){
        int id=++document; ++render;++findTask;++thumbTask;nearby.evictAll();count=0;uri=null;query="";hits.clear();result=-1;rotation=0;opening=true;applyAwake();
        setFull(false);frame();view=null;
        LinearLayout line=row();line.setPadding(d(12),d(12),d(12),0);line.addView(button("‹", "Back to library",false,this::closeReader));root.addView(line);
        TextView loading=text("Opening document…",18,MUTED);loading.setGravity(Gravity.CENTER);root.addView(loading,new LinearLayout.LayoutParams(-1,0,1));
        io.execute(()->{
            drop();if(id!=document)return;
            ParcelFileDescriptor fd=null;
            try {
                String title=sample?"Quiet PDF — Sample.pdf":displayName(u);
                if(sample){temporary=File.createTempFile("sample-",".pdf",getCacheDir());try(InputStream in=getAssets().open("sample.pdf");OutputStream out=new FileOutputStream(temporary)){copy(in,out,null);}fd=ParcelFileDescriptor.open(temporary,ParcelFileDescriptor.MODE_READ_ONLY);}
                else {
                    fd=getContentResolver().openFileDescriptor(u,"r");if(fd==null)throw new IOException();
                    try{android.system.Os.lseek(fd.getFileDescriptor(),0,android.system.OsConstants.SEEK_SET);}
                    catch(android.system.ErrnoException ex){fd.close();fd=null;temporary=File.createTempFile("reader-",".pdf",getCacheDir());try(InputStream in=getContentResolver().openInputStream(u);OutputStream out=new FileOutputStream(temporary)){copy(in,out,null);}fd=ParcelFileDescriptor.open(temporary,ParcelFileDescriptor.MODE_READ_ONLY);}
                }
                long length=fd.getStatSize();pdf=Build.VERSION.SDK_INT>=35?Modern.open(fd,password):new PdfRenderer(fd);fd=null;
                int pages=pdf.getPageCount();if(pages<1)throw new IOException();
                runOnUiThread(()->{
                    if(id!=document||isFinishing())return;
                    opening=false;uri=u;demo=sample;persist=saved;locked=password!=null;name=title;count=pages;bytes=length;
                    int resume=0;if(saved){Recent r=getEntry(recents,u.toString());if(r==null)r=getEntry(favorites,u.toString());if(r!=null)resume=r.page;}
                    page=Math.max(0,Math.min(pages-1,start>=0?start:resume));reader();showPage(page);
                });
            }catch(Exception e){
                drop();runOnUiThread(()->{
                    if(id!=document||isFinishing())return;opening=false;home();
                    if(e instanceof SecurityException && Build.VERSION.SDK_INT>=35 && (password!=null || (e.getMessage()!=null && e.getMessage().toLowerCase(Locale.ROOT).contains("password")))) passwordPrompt(u,saved,start,password!=null);
                    else new AlertDialog.Builder(this).setTitle("Could not open PDF").setMessage(Build.VERSION.SDK_INT<35?"The file may be damaged, unavailable, or password-protected. Password-protected PDFs require Android 15 or newer.":"The file may be damaged, inaccessible, or use unsupported encryption. Try opening it again from the Android file picker.").setPositiveButton("OK",null).show();
                });
            }finally{if(fd!=null)try{fd.close();}catch(IOException ignored){}}
        });
    }
    String displayName(Uri u){
        try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst()&&!c.isNull(0)){String s=c.getString(0).trim();if(!s.isEmpty())return s.length()>200?s.substring(0,200):s;}}
        catch(RuntimeException ignored){}return "Document.pdf";
    }
    void passwordPrompt(Uri u,boolean saved,int start,boolean retry){
        EditText field=new EditText(this);field.setSingleLine(true);field.setHint("PDF password");field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        fieldDialog(retry?"Password not accepted":"Password required",field,"Unlock",()->open(u,false,saved,start,field.getText().toString()));
    }
    void fieldDialog(String title,EditText e,String label,Runnable done){
        LinearLayout wrap=column();wrap.setPadding(d(22),0,d(22),0);wrap.addView(e);
        AlertDialog a=new AlertDialog.Builder(this).setTitle(title).setView(wrap).setNegativeButton("Cancel",null).setPositiveButton(label,(x,y)->done.run()).create();
        e.requestFocus();if(a.getWindow()!=null)a.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);a.show();
    }
    static void copy(InputStream in,OutputStream out,CancellationSignal cancel)throws IOException{
        if(in==null)throw new IOException();byte[] buffer=new byte[65536];int n;
        while((n=in.read(buffer))!=-1){if(cancel!=null)cancel.throwIfCanceled();out.write(buffer,0,n);}
    }
    void drop(){if(pdf!=null){pdf.close();pdf=null;}if(temporary!=null){temporary.delete();temporary=null;}}
    void closeReader(){++document;++render;++findTask;++thumbTask;nearby.evictAll();count=0;uri=null;opening=false;applyAwake();io.execute(this::drop);home();}
    @Override public void onBackPressed(){if(full)setFull(false);else if(count>0||opening)closeReader();else super.onBackPressed();}
    @Override protected void onDestroy(){++document;++render;++findTask;++thumbTask;io.execute(this::drop);io.shutdown();printing.shutdown();super.onDestroy();}

    void reader(){
        frame();header=row();footer=row();header.setPadding(d(8),d(5),d(8),d(5));footer.setPadding(d(8),d(5),d(8),d(5));
        root.addView(header,new LinearLayout.LayoutParams(-1,-2));
        header.addView(button("‹","Back to library",false,this::closeReader));
        TextView title=text(name,15,INK);title.setTypeface(null,Typeface.BOLD);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);title.setPadding(d(10),0,d(4),0);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        addControl(header,button("Find", "Find text",false,this::searchDialog));
        bookmark=button("☆", "Bookmark page",false,this::toggleBookmark);addControl(header,bookmark);
        TextView more=button("⋮","Reader options",false,()->{});more.setTextSize(22);more.setOnClickListener(v->menu(more));addControl(header,more);
        view=new PageView();root.addView(view,new LinearLayout.LayoutParams(-1,0,1));
        bottom=column();root.addView(bottom,new LinearLayout.LayoutParams(-1,-2));
        matches=row();matches.setPadding(d(8),0,d(8),0);bottom.addView(matches);matches.setVisibility(View.GONE);
        matches.addView(button("‹","Previous match",false,()->stepMatch(-1)));
        matchLabel=button("Results","Search results",false,this::results);matches.addView(matchLabel,new LinearLayout.LayoutParams(0,-2,1));
        addControl(matches,button("›","Next match",false,()->stepMatch(1)));addControl(matches,button("×","Clear search",false,this::clearSearch));
        scrubber=new SeekBar(this);scrubber.setContentDescription("Page slider");scrubber.setMax(count-1);scrubber.setVisibility(count>1?View.VISIBLE:View.GONE);bottom.addView(scrubber,new LinearLayout.LayoutParams(-1,d(36)));
        dragging=false;scrubber.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar bar){dragging=true;}
            public void onProgressChanged(SeekBar bar,int progress,boolean user){if(user){if(dragging)pageCounter(progress);else if(progress!=page)showPage(progress);}}
            public void onStopTrackingTouch(SeekBar bar){dragging=false;if(bar.getProgress()!=page)showPage(bar.getProgress());else pageCounter(page);}
        });
        bottom.addView(footer,new LinearLayout.LayoutParams(-1,-2));
        prev=button("‹","Previous page",false,()->showPage(page-1));footer.addView(prev);
        counter=button("1 / 1",null,false,this::jump);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);cp.setMarginStart(d(5));footer.addView(counter,cp);
        next=button("›","Next page",false,()->showPage(page+1));addControl(footer,next);
        addControl(footer,button("Pages","Page thumbnails",false,()->thumbnails(false)));
    }
    void menu(View anchor){
        PopupMenu menu=new PopupMenu(this,anchor);String[] labels={"Open another PDF","Bookmarks",night?"Turn off night mode":"Night mode",width?"Fit whole page":"Fit page width","Rotate clockwise","Full screen","Keep screen on","Share PDF","Print PDF", "Reading controls", "Copy page text",isFavorite()?"Remove from favorites":"Add to favorites","Save a copy","Document info","Reading preferences"};
        for(int i=0;i<labels.length;i++)menu.getMenu().add(0,i,i,labels[i]);MenuItem awake=menu.getMenu().findItem(6);awake.setCheckable(true);awake.setChecked(prefs.getBoolean("awake",false));applyAwake();
        menu.getMenu().findItem(7).setEnabled(!demo);menu.getMenu().findItem(8).setEnabled(!locked);menu.getMenu().findItem(10).setEnabled(Build.VERSION.SDK_INT>=35&&!locked);
        menu.getMenu().findItem(11).setEnabled(persist&&uri!=null);
        menu.setOnMenuItemClickListener(item->{switch(item.getItemId()){
            case 0:pick();break;case 1:thumbnails(true);break;
            case 2:night=!night;if(night)sepia=false;prefs.edit().putBoolean("night",night).putBoolean("sepia",sepia).apply();view.invalidate();break;
            case 3:width=!width;prefs.edit().putBoolean("width",width).apply();view.reset();break;
            case 4:rotation=(rotation+90)%360;view.reset();break;
            case 5:setFull(true);break;
            case 6:prefs.edit().putBoolean("awake",!item.isChecked()).apply();applyAwake();break;
            case 7:share();break;case 8:printPdf();break;
            case 9:new AlertDialog.Builder(this).setTitle("Reading controls").setMessage("Swipe to turn pages. Pinch or double-tap to zoom, and drag to pan. Use the slider or tap the page counter to jump. Tap once in full screen to bring back the controls.").setPositiveButton("OK",null).show();break;
            case 10:copyPage();break;
            case 11:toggleFavorite();break;case 12:saveCopy();break;case 13:documentInfo();break;case 14:preferences();break;
        }return true;});menu.show();
    }
    void preferences(){
        String[] settings={"Sepia page color","Vertical page swipes","Volume buttons turn pages"};boolean[] state={sepia,vertical,volume};
        new AlertDialog.Builder(this).setTitle("Reading preferences").setMultiChoiceItems(settings,state,(a,b,c)->state[b]=c).setNegativeButton("Cancel",null).setPositiveButton("Apply",(a,b)->{
            sepia=state[0];vertical=state[1];volume=state[2];if(sepia)night=false;
            prefs.edit().putBoolean("sepia",sepia).putBoolean("night",night).putBoolean("vertical",vertical).putBoolean("volume",volume).apply();view.invalidate();
        }).show();
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        int key=e.getKeyCode();if(volume&&view!=null&&count>0&&hasWindowFocus()&&(key==KeyEvent.KEYCODE_VOLUME_UP||key==KeyEvent.KEYCODE_VOLUME_DOWN)){
            if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0)showPage(page+(key==KeyEvent.KEYCODE_VOLUME_DOWN?1:-1));return true;
        }return super.dispatchKeyEvent(e);
    }
    void applyAwake(){if(count>0&&prefs.getBoolean("awake",false))getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);}
    void setFull(boolean enabled){
        full=enabled;if(header!=null)header.setVisibility(enabled?View.GONE:View.VISIBLE);if(bottom!=null)bottom.setVisibility(enabled?View.GONE:View.VISIBLE);
        // Unlike Window#getInsetsController, the decor view is safe before attachment.
        View decor=getWindow().getDecorView();
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController controller=decor.getWindowInsetsController();
            if(controller!=null){controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);if(enabled)controller.hide(WindowInsets.Type.systemBars());else controller.show(WindowInsets.Type.systemBars());}
        }else decor.setSystemUiVisibility(enabled?(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION):0);
    }
    void jump(){EditText n=new EditText(this);n.setSingleLine(true);n.setHint("1–"+count);n.setInputType(InputType.TYPE_CLASS_NUMBER);n.setText(Integer.toString(page+1));n.selectAll();fieldDialog("Go to page",n,"Go",()->{try{int p=Integer.parseInt(n.getText().toString());if(p<1||p>count)throw new NumberFormatException();showPage(p-1);}catch(NumberFormatException e){toast("Enter a page between 1 and "+count+".");}});}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    void pageCounter(int p){counter.setText((p+1)+" / "+count);counter.setContentDescription("Page "+(p+1)+" of "+count+". Go to page");}

    void showPage(int target){
        if(target<0||target>=count||view==null)return;
        page=target;int id=document, job=++render;PageView dest=view;
        pageCounter(target);scrubber.setProgress(target);
        prev.setEnabled(target>0);prev.setAlpha(target>0?1f:.4f);next.setEnabled(target<count-1);next.setAlpha(target<count-1?1f:.4f);
        bookmarkLabel();remember();applyAwake();
        RenderedPage cached=nearby.get(target);
        if(cached!=null)dest.setPage(cached.bitmap,cached.width,cached.height,"Page "+(target+1));
        else dest.setPage(null,0,0,"Rendering page…");
        int following=target+1<count?target+1:-1;
        io.execute(()->{
            if(id!=document||job!=render||pdf==null)return;
            if(cached==null)try{
                RenderedPage p=renderPage(target);
                runOnUiThread(()->{if(id==document&&job==render){nearby.put(target,p);dest.setPage(p.bitmap,p.width,p.height,"Page "+(target+1));}else p.bitmap.recycle();});
            }catch(RuntimeException|OutOfMemoryError e){runOnUiThread(()->{if(id==document&&job==render)dest.setPage(null,0,0,"Could not render this page");});return;}
            if(following>=0&&id==document&&job==render&&nearby.get(following)==null)try{
                RenderedPage p=renderPage(following);
                runOnUiThread(()->{if(id==document)nearby.put(following,p);else p.bitmap.recycle();});
            }catch(RuntimeException|OutOfMemoryError ignored){}
        });
    }
    RenderedPage renderPage(int index){try(PdfRenderer.Page p=pdf.openPage(index)){return new RenderedPage(bitmap(p,2000),p.getWidth(),p.getHeight());}}
    @Override public void onLowMemory(){super.onLowMemory();nearby.evictAll();}
    Bitmap bitmap(PdfRenderer.Page p,int size){
        float scale=(float)size/Math.max(p.getWidth(),p.getHeight());
        Bitmap b=Bitmap.createBitmap(Math.max(1,Math.round(p.getWidth()*scale)),Math.max(1,Math.round(p.getHeight()*scale)),Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.WHITE);Matrix m=new Matrix();m.setScale(scale,scale);p.render(b,null,m,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);return b;
    }
    void remember(){
        if(!persist||uri==null)return;String key=uri.toString();for(Iterator<Recent> i=recents.iterator();i.hasNext();)if(i.next().uri.equals(key))i.remove();recents.add(0,new Recent(key,name,page));
        while(recents.size()>20)recents.remove(recents.size()-1);saveRecents();
        Recent f=getEntry(favorites,key);if(f!=null&&(f.page!=page||!f.name.equals(name))){f.page=page;f.name=name;saveLibrary("favorites",favorites);}
    }
    void saveRecents(){saveLibrary("recent",recents);}
    void saveLibrary(String key,List<Recent> entries){
        JSONArray a=new JSONArray();for(Recent r:entries){try{a.put(new JSONObject().put("uri",r.uri).put("name",r.name).put("page",r.page));}catch(JSONException ignored){}}
        prefs.edit().putString(key,a.toString()).apply();
    }
    void loadLibrary(String key,List<Recent> entries){
        try{JSONArray a=new JSONArray(prefs.getString(key,"[]"));for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);entries.add(new Recent(o.getString("uri"),o.getString("name"),o.getInt("page")));}}catch(JSONException ignored){}
    }
    Recent getEntry(List<Recent> entries,String key){for(Recent r:entries)if(r.uri.equals(key))return r;return null;}
    boolean isFavorite(){return uri!=null&&getEntry(favorites,uri.toString())!=null;}
    void toggleFavorite(){
        if(!persist||uri==null)return;String key=uri.toString();Recent saved=getEntry(favorites,key);
        if(saved!=null){favorites.remove(saved);toast("Removed from favorites");}
        else {if(favorites.size()>=50){toast("Remove a favorite before adding another.");return;}favorites.add(0,new Recent(key,name,page));toast("Added to favorites");}
        saveLibrary("favorites",favorites);
    }
    String markKey(){return "marks:"+(demo?"sample":uri);}
    Set<String> marks(){return new HashSet<>(prefs.getStringSet(markKey(),Collections.emptySet()));}
    void bookmarkLabel(){boolean yes=marks().contains(""+page);bookmark.setText(yes?"★":"☆");bookmark.setTextColor(yes?ACCENT:INK);bookmark.setContentDescription(yes?"Remove bookmark":"Bookmark page");}
    void toggleBookmark(){Set<String> set=marks();String item=""+page;boolean removed=set.remove(item);if(!removed)set.add(item);prefs.edit().putStringSet(markKey(),set).apply();bookmarkLabel();toast(removed?"Bookmark removed":"Page bookmarked");}

    void thumbnails(boolean saved){
        ArrayList<Integer> selection=new ArrayList<>();if(saved){for(String s:marks())try{int n=Integer.parseInt(s);if(n>=0&&n<count)selection.add(n);}catch(NumberFormatException ignored){}Collections.sort(selection);}
        if(saved&&selection.isEmpty()){toast("No bookmarks yet. Tap the star to add one.");return;}
        GridView grid=new GridView(this);grid.setNumColumns(3);grid.setVerticalSpacing(d(8));grid.setHorizontalSpacing(d(6));grid.setPadding(d(10),d(8),d(10),d(8));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(saved?"Bookmarks":"Pages").setView(grid).setNegativeButton("Close",null).create();
        int id=document, token=++thumbTask, total=saved?selection.size():count;
        android.util.LruCache<Integer,Bitmap> cache=new android.util.LruCache<>(42);
        grid.setAdapter(new BaseAdapter(){
            public int getCount(){return total;}public Object getItem(int pos){return saved?selection.get(pos):pos;}public long getItemId(int pos){return (int)getItem(pos);}
            public View getView(int pos,View recycled,android.view.ViewGroup parent){
                int index=(int)getItem(pos);LinearLayout cell=column();cell.setGravity(Gravity.CENTER);cell.setPadding(d(3),d(5),d(3),d(5));cell.setBackground(box(PANEL,10));
                ImageView img=new ImageView(ReaderActivity.this);img.setScaleType(ImageView.ScaleType.FIT_CENTER);cell.addView(img,new LinearLayout.LayoutParams(-1,d(92)));TextView caption=text("Page "+(index+1),12,INK);cell.addView(caption);cell.setContentDescription("Page "+(index+1));
                Bitmap cached=cache.get(index);if(cached!=null)img.setImageBitmap(cached);else io.execute(()->{
                    if(id!=document||token!=thumbTask||pdf==null)return;
                    try(PdfRenderer.Page p=pdf.openPage(index)){Bitmap b=bitmap(p,160);runOnUiThread(()->{if(token==thumbTask&&id==document){cache.put(index,b);img.setImageBitmap(b);}else b.recycle();});}catch(RuntimeException ignored){}
                });return cell;
            }
        });
        grid.setOnItemClickListener((a,v,pos,n)->{dialog.dismiss();showPage(saved?selection.get(pos):pos);});dialog.setOnDismissListener(a->++thumbTask);dialog.show();
        android.widget.FrameLayout.LayoutParams gp=new android.widget.FrameLayout.LayoutParams(-1,d(Math.min(440,Math.max(125,((total+2L)/3)*125))));grid.setLayoutParams(gp);
        if(!saved)grid.setSelection(page);
    }

    void searchDialog(){
        if(Build.VERSION.SDK_INT<35){new AlertDialog.Builder(this).setTitle("Find text").setMessage("PDF text search requires Android 15 or newer.").setPositiveButton("OK",null).show();return;}
        EditText term=new EditText(this);term.setSingleLine(true);term.setHint("Word or phrase");term.setText(query);term.selectAll();
        if(query.isEmpty())fieldDialog("Find in PDF",term,"Find",()->find(term.getText().toString().trim()));
        else {
            LinearLayout wrap=column();wrap.setPadding(d(20),0,d(20),0);wrap.addView(term);TextView summary=text(hits.size()+" matches for “"+query+"”",14,MUTED);wrap.addView(summary);
            new AlertDialog.Builder(this).setTitle("Find in PDF").setView(wrap).setPositiveButton("Find",(a,b)->find(term.getText().toString().trim())).setNegativeButton("Clear",(a,b)->clearSearch()).setNeutralButton("Results",(a,b)->results()).show();
        }
    }
    void find(String term){
        if(term.isEmpty()){toast("Enter a word or phrase.");return;}
        clearSearch();int id=document, task=++findTask, pages=count;query=term;
        ProgressDialog progress=new ProgressDialog(this);progress.setMessage("Searching for “"+term+"”…");progress.setButton(DialogInterface.BUTTON_NEGATIVE,"Cancel",(a,b)->++findTask);progress.setOnCancelListener(a->++findTask);progress.show();
        io.execute(()->{
            ArrayList<Hit> found=new ArrayList<>();boolean capped=false, error=false;
            try{for(int i=0;i<pages;i++){
                if(id!=document||task!=findTask||pdf==null)break;
                try(PdfRenderer.Page p=pdf.openPage(i)){Modern.search(p,i,term,found);}
                if(found.size()>=2000){found.subList(2000,found.size()).clear();capped=true;break;}
            }}catch(RuntimeException e){error=true;}
            boolean limit=capped,failed=error;
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;progress.dismiss();if(id!=document||task!=findTask)return;
                hits=found;if(failed){toast("Could not search this document.");return;}
                if(hits.isEmpty()){toast("No matches. Scanned images aren’t searchable without a text layer.");return;}
                if(limit)toast("Showing the first 2,000 matches.");updateMatches();results();
            });
        });
    }
    void results(){
        if(hits.isEmpty()){toast("No search results.");return;}
        String[] rows=new String[hits.size()];for(int i=0;i<rows.length;i++)rows[i]="Page "+(hits.get(i).page+1)+"  ·  Match "+(i+1);
        new AlertDialog.Builder(this).setTitle("Matches for “"+query+"”").setSingleChoiceItems(rows,result,(a,b)->{a.dismiss();selectMatch(b);}).setNegativeButton("Close",null).show();
    }
    void clearSearch(){++findTask;query="";hits.clear();result=-1;updateMatches();if(view!=null)view.invalidate();}
    void updateMatches(){if(matches!=null){matches.setVisibility(hits.isEmpty()?View.GONE:View.VISIBLE);matchLabel.setText(result<0?hits.size()+" matches":(result+1)+" of "+hits.size()+" matches");}}
    void stepMatch(int delta){if(!hits.isEmpty())selectMatch(result<0?(delta>0?0:hits.size()-1):(result+delta+hits.size())%hits.size());}
    void selectMatch(int selected){result=selected;updateMatches();int target=hits.get(selected).page;if(target!=page)showPage(target);else view.invalidate();}
    void copyPage(){
        int id=document,target=page;
        io.execute(()->{
            if(id!=document||pdf==null)return;
            try(PdfRenderer.Page p=pdf.openPage(target)){
                String value=Modern.text(p);
                runOnUiThread(()->{if(id!=document)return;if(value.trim().isEmpty()){toast("This page has no selectable text.");return;}
                    android.content.ClipboardManager clip=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                    if(clip!=null){clip.setPrimaryClip(ClipData.newPlainText("PDF page text",value));toast("Page text copied");}
                });
            }catch(RuntimeException e){runOnUiThread(()->{if(id==document)toast("Could not copy text from this page.");});}
        });
    }
    void share(){
        if(uri==null)return;
        Intent i=new Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri(name,uri));try{startActivity(Intent.createChooser(i,"Share PDF"));}catch(RuntimeException e){toast("Sharing is not available for this file.");}
    }
    void documentInfo(){
        String size=bytes<0?"": "\nSize: "+android.text.format.Formatter.formatFileSize(this,bytes);
        new AlertDialog.Builder(this).setTitle("Document info").setMessage(name+"\n\nPages: "+count+"\nCurrent page: "+(page+1)+size+(locked?"\nPassword-protected":"")).setPositiveButton("OK",null).show();
    }
    void saveCopy(){
        if(uri==null&&!demo)return;
        String base=name.toLowerCase(Locale.ROOT).endsWith(".pdf")?name.substring(0,name.length()-4):name;
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf").putExtra(Intent.EXTRA_TITLE,base+" - copy.pdf");
        copySource=uri;copySample=demo;
        try{startActivityForResult(i,2);}catch(ActivityNotFoundException e){copySource=null;copySample=false;toast("No Android file picker is available.");}
    }
    void writeCopy(Uri source,boolean sample,Uri dest){
        if(dest.equals(source)){toast("Choose a different file for the copy.");return;}
        printing.execute(()->{
            try(InputStream in=sample?getAssets().open("sample.pdf"):getContentResolver().openInputStream(source);OutputStream out=getContentResolver().openOutputStream(dest,"wt")){
                if(out==null)throw new IOException();copy(in,out,null);
            }catch(Exception e){runOnUiThread(()->toast("Could not save the PDF copy."));return;}
            runOnUiThread(()->toast("PDF copy saved"));
        });
    }
    void printPdf(){
        final Uri source=uri;final boolean sample=demo;final int pages=count;final String title=name;
        PrintManager manager=(PrintManager)getSystemService(PRINT_SERVICE);if(manager==null){toast("Printing is unavailable.");return;}
        manager.print(title,new PrintDocumentAdapter(){
            @Override public void onLayout(PrintAttributes old,PrintAttributes attrs,CancellationSignal signal,LayoutResultCallback cb,Bundle extras){
                if(signal.isCanceled())cb.onLayoutCancelled();else cb.onLayoutFinished(new PrintDocumentInfo.Builder(title).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pages).build(),!attrs.equals(old));
            }
            @Override public void onWrite(PageRange[] requested,ParcelFileDescriptor dest,CancellationSignal cancel,WriteResultCallback cb){
                printing.execute(()->{
                    try(OutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(dest);InputStream in=sample?getAssets().open("sample.pdf"):getContentResolver().openInputStream(source)){copy(in,out,cancel);}
                    catch(OperationCanceledException e){cb.onWriteCancelled();return;}catch(Exception e){cb.onWriteFailed("Could not copy the PDF for printing.");return;}
                    if(cancel.isCanceled())cb.onWriteCancelled();else cb.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
                });
            }
        },new PrintAttributes.Builder().build());
    }

    final class PageView extends View {
        final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG), marker=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Matrix transform=new Matrix();
        final ColorMatrixColorFilter dark=new ColorMatrixColorFilter(new float[]{-.83f,0,0,0,239,0,-.83f,0,0,0,246,0,0,-.83f,0,250,0,0,0,1,0});
        final ColorMatrixColorFilter warm=new ColorMatrixColorFilter(new float[]{.96f,0,0,0,5, 0,.88f,0,0,11, 0,0,.74f,0,18, 0,0,0,1,0});
        Bitmap b;int pw,ph;String label="";float zoom=1,x,y;boolean multi;
        final ScaleGestureDetector pinch;final GestureDetector gestures;
        PageView(){
            super(ReaderActivity.this);setFocusable(true);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            pinch=new ScaleGestureDetector(ReaderActivity.this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                @Override public boolean onScale(ScaleGestureDetector detector){zoomAt(zoom*detector.getScaleFactor(),detector.getFocusX(),detector.getFocusY());return true;}
            });pinch.setQuickScaleEnabled(false);
            gestures=new GestureDetector(ReaderActivity.this,new GestureDetector.SimpleOnGestureListener(){
                @Override public boolean onDown(MotionEvent e){return true;}
                @Override public boolean onSingleTapConfirmed(MotionEvent e){return performClick();}
                @Override public boolean onDoubleTap(MotionEvent e){if(zoom>1.02f)reset();else zoomAt(2.4f,e.getX(),e.getY());return true;}
                @Override public boolean onScroll(MotionEvent a,MotionEvent c,float dx,float dy){if(!multi&&!pinch.isInProgress()){x-=dx;y-=dy;clamp();invalidate();}return true;}
                @Override public boolean onFling(MotionEvent a,MotionEvent c,float vx,float vy){if(a==null||multi||zoom>1.04f)return false;float dx=c.getX()-a.getX(),dy=c.getY()-a.getY();float main=vertical?dy:dx,cross=vertical?dx:dy;
                    if(vertical&&b!=null&&bh()*base()>getHeight())return false;
                    if(Math.abs(main)>d(48)&&Math.abs(main)>Math.abs(cross)*1.25f){showPage(page+(main<0?1:-1));return true;}return false;}
            });
        }
        @Override public boolean performClick(){super.performClick();if(full)setFull(false);return true;}
        void setPage(Bitmap bitmap,int pageW,int pageH,String message){b=bitmap;pw=pageW;ph=pageH;label=message;setContentDescription(message);reset();}
        void reset(){zoom=1;x=y=0;invalidate();}
        float bw(){return rotation%180==0?b.getWidth():b.getHeight();}
        float bh(){return rotation%180==0?b.getHeight():b.getWidth();}
        float base(){float w=Math.max(1,getWidth()-d(16))/bw();return width?w:Math.min(w,Math.max(1,getHeight()-d(16))/bh());}
        void zoomAt(float z,float fx,float fy){if(b==null)return;z=Math.max(1,Math.min(5,z));float f=z/zoom;x=(fx-getWidth()/2f)*(1-f)+x*f;y=(fy-getHeight()/2f)*(1-f)+y*f;zoom=z;clamp();invalidate();}
        void clamp(){if(b==null)return;float s=base()*zoom;float mx=Math.max(0,(bw()*s-getWidth())/2), my=Math.max(0,(bh()*s-getHeight())/2);x=Math.max(-mx,Math.min(mx,x));y=Math.max(-my,Math.min(my,y));}
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){clamp();}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);c.drawColor(night?0xff101013:0xff333037);
            if(b==null){marker.setColor(MUTED);marker.setTextSize(d(15));marker.setTextAlign(Paint.Align.CENTER);c.drawText(label,getWidth()/2f,getHeight()/2f,marker);return;}
            float s=base()*zoom;
            transform.reset();transform.postTranslate(-b.getWidth()/2f,-b.getHeight()/2f);transform.postRotate(rotation);transform.postScale(s,s);transform.postTranslate(getWidth()/2f+x,getHeight()/2f+y);
            paint.setColorFilter(night?dark:sepia?warm:null);c.drawBitmap(b,transform,paint);
            if(result>=0&&result<hits.size()&&hits.get(result).page==page){
                c.save();c.concat(transform);c.scale((float)b.getWidth()/pw,(float)b.getHeight()/ph);marker.setColor(0x99ffbf27);
                for(RectF rect:hits.get(result).bounds)c.drawRect(rect,marker);c.restore();
            }
        }
        @Override public boolean onTouchEvent(MotionEvent e){if(e.getActionMasked()==MotionEvent.ACTION_DOWN)multi=false;if(e.getPointerCount()>1)multi=true;pinch.onTouchEvent(e);gestures.onTouchEvent(e);return true;}
        @Override public boolean onKeyDown(int code,KeyEvent e){if(code==KeyEvent.KEYCODE_DPAD_LEFT||code==KeyEvent.KEYCODE_PAGE_UP){showPage(page-1);return true;}if(code==KeyEvent.KEYCODE_DPAD_RIGHT||code==KeyEvent.KEYCODE_PAGE_DOWN){showPage(page+1);return true;}return super.onKeyDown(code,e);}
    }
}
