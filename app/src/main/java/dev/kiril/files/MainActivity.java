package dev.kiril.files;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.text.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    final int ink=0xffedf3ef, green=0xff8dd9b7, muted=0xffa4b6ad, bg=0xff101713;
    final int surface=0xff1b2620, control=0xff25372d, active=0xff355943;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    final ExecutorService thumbnails=new ThreadPoolExecutor(2,2,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(32),new ThreadPoolExecutor.DiscardOldestPolicy());
    final android.util.LruCache<String,android.graphics.Bitmap> thumbCache=new android.util.LruCache<String,android.graphics.Bitmap>(12*1024*1024){@Override protected int sizeOf(String key,android.graphics.Bitmap value){return value.getByteCount();}};
    final SelectionSet<File> selected=new SelectionSet<>();
    final ArrayList<Item> items=new ArrayList<>();
    int columns=2;
    final RecentIndex recentIndex=new RecentIndex(Integer.MAX_VALUE);
    boolean recentIndexLoaded=false;
    long recentReadAt=0;
    final LinkedHashMap<String,List<Item>> folderCache=new LinkedHashMap<>(8,0.75f,true);
    final Map<String,Long> folderStamps=new HashMap<>();
    List<Item> recentCache=null;
    android.database.ContentObserver mediaObserver;
    boolean recentDirty=true;
    PhotoViewer photoViewer;
    final Handler recentHandler=new Handler(Looper.getMainLooper());
    final Map<String,FileObserver> fileObservers=new HashMap<>();
    long recentStart;
    final Set<String> pendingCreates=ConcurrentHashMap.newKeySet();

    File root=Environment.getExternalStorageDirectory(), current=root;
    File trashRoot;
    String section="folders",filter="all",query="",sort="name";
    LinearLayout screen, actions, nav, filterBar; HorizontalScrollView toolsBar; ScrollView folderScroll; TextView title, subtitle, status, empty; GridView list; EditText search;
    BaseAdapter adapter; boolean busy=false, loaded=false, hidden=false; volatile int generation=0;
    android.content.SharedPreferences prefs;
    record Item(File file,String name,String detail,long date,File trash,boolean directory,long bytes) {
        Item(File file,String name,String detail,long date,File trash){this(file,name,detail,date,trash,file.isDirectory(),file.length());}
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state); prefs=getSharedPreferences("settings",0); hidden=prefs.getBoolean("hidden",false);columns=prefs.getInt("columns",2);
        trashRoot=new File(root,".FilePocketTrash");
        if(state!=null) {section=state.getString("section","folders"); current=new File(state.getString("path",root.getPath())); filter=state.getString("filter","all");}
        recentStart=prefs.getLong("recentStartV3",0);
        if(recentStart==0){recentStart=System.currentTimeMillis();prefs.edit().putLong("recentStartV3",recentStart).apply();}
        build();
        for(String path:new String[]{"","Download","Documents","DCIM","DCIM/Camera","Pictures","Movies","Music"})watchFolder(new File(root,path));
        mediaObserver=new android.database.ContentObserver(new Handler(Looper.getMainLooper())){
            @Override public void onChange(boolean selfChange){newFilesChanged();}
        };
        getContentResolver().registerContentObserver(MediaStore.Files.getContentUri("external"),true,mediaObserver);
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putString("section",section);b.putString("path",current.getPath());b.putString("filter",filter);}
    boolean allowed(){return Build.VERSION.SDK_INT>=30?Environment.isExternalStorageManager():checkSelfPermission("android.permission.WRITE_EXTERNAL_STORAGE")==PackageManager.PERMISSION_GRANTED;}
    @Override protected void onResume(){
        super.onResume();
        if(allowed()) {if(!loaded){loaded=true;refresh();}}
        else {status.setText("Разрешите доступ к файлам для начала работы");new AlertDialog.Builder(this).setTitle("Доступ к памяти телефона").setMessage("Для просмотра папок и операций с файлами разрешите доступ к общей памяти.").setPositiveButton("Разрешить",(d,w)->permission()).setNegativeButton("Позже",null).show();}
    }
    void permission(){if(Build.VERSION.SDK_INT>=30){try{startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.parse("package:"+getPackageName())));}catch(Exception e){startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));}}else requestPermissions(new String[]{"android.permission.READ_EXTERNAL_STORAGE","android.permission.WRITE_EXTERNAL_STORAGE"},1);}
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(allowed())refresh();}
    int dp(int x){return (int)(x*getResources().getDisplayMetrics().density);}
    TextView text(String value,int size,int color){TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setTextColor(color);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    LinearLayout row(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    TextView button(String value,Runnable run){TextView t=text(value,14,green);t.setGravity(Gravity.CENTER);t.setPadding(dp(12),dp(12),dp(12),dp(12));t.setBackground(shape(control,14));t.setOnClickListener(v->run.run());return t;}
    void addButton(LinearLayout r,String value,Runnable run){TextView b=button(value,run);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.setMargins(dp(3),dp(3),dp(3),dp(3));r.addView(b,p);}
    void build(){
        screen=new LinearLayout(this);screen.setOrientation(LinearLayout.VERTICAL);screen.setPadding(dp(16),dp(8),dp(16),0);screen.setBackgroundColor(bg);setContentView(screen);
        LinearLayout heading=row();TextView brand=text("FILE POCKET",13,green);brand.setTypeface(null,Typeface.BOLD);heading.addView(brand,new LinearLayout.LayoutParams(0,dp(42),1));addButton(heading,"Вид",()->chooseColumns());addButton(heading,"⚙",()->settings());screen.addView(heading);
        title=text("Недавние",30,ink);title.setTypeface(null,Typeface.BOLD);screen.addView(title);
        subtitle=text("Все недавно добавленные файлы",12,muted);subtitle.setPadding(0,dp(4),0,dp(12));subtitle.setMaxLines(2);screen.addView(subtitle);
        search=new EditText(this);search.setTextColor(ink);search.setHintTextColor(muted);search.setSingleLine(true);search.setTextSize(15);search.setHint("Поиск по имени в текущем разделе");search.setPadding(dp(14),0,dp(14),0);search.setBackground(shape(surface,16));screen.addView(search,new LinearLayout.LayoutParams(-1,dp(48)));
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){} public void onTextChanged(CharSequence s,int a,int b,int c){query=s.toString();applyFilter();}public void afterTextChanged(Editable e){}});
        filterBar=row();LinearLayout filters=filterBar;String[] labels={"Все","Фото","Видео","Файлы"},keys={"all","image","video","file"};for(int i=0;i<4;i++){final String k=keys[i];TextView b=button(labels[i],()->{filter=k;applyFilter();});b.setTag(k);LinearLayout.LayoutParams chip=new LinearLayout.LayoutParams(0,dp(44),1);chip.setMargins(dp(3),0,dp(3),0);filters.addView(b,chip);}LinearLayout.LayoutParams filterSpace=new LinearLayout.LayoutParams(-1,-2);filterSpace.setMargins(0,dp(12),0,dp(8));screen.addView(filters,filterSpace);
        LinearLayout tools=row();TextView back=button("‹ Назад",()->up());back.setTypeface(null,Typeface.BOLD);back.setTextColor(ink);back.setBackground(shape(active,14));tools.addView(back);addButton(tools,"＋ Папка",()->newFolder());addButton(tools,"Сортировка",()->sortDialog());addButton(tools,"↻",()->refresh(true));HorizontalScrollView ts=new HorizontalScrollView(this);toolsBar=ts;ts.setHorizontalScrollBarEnabled(false);ts.addView(tools);screen.addView(ts);
        status=text("Загрузка…",12,muted);status.setPadding(0,dp(5),0,dp(5));status.setOnClickListener(v->{if(!allowed())permission();});screen.addView(status);
        list=new GridView(this);list.setNumColumns(columns);list.setHorizontalSpacing(dp(12));list.setVerticalSpacing(dp(12));list.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));list.setPadding(0,dp(8),0,dp(12));list.setClipToPadding(false);list.setCacheColorHint(bg);adapter=new BaseAdapter(){public int getCount(){return visible.size();}public Object getItem(int p){return visible.get(p);}public long getItemId(int p){return p;}public View getView(int p,View old,android.view.ViewGroup parent){return itemView(visible.get(p));}};list.setAdapter(adapter);screen.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        empty=text("Здесь пока нет файлов\nПопробуйте другой раздел или фильтр",16,muted);empty.setGravity(Gravity.CENTER);screen.addView(empty,new LinearLayout.LayoutParams(-1,0,1));list.setEmptyView(empty);
        list.setOnItemClickListener((p,v,pos,id)->{Item item=visible.get(pos);if(section.equals("folders")){navigate(item.file());return;}if(!selected.isEmpty()||section.equals("trash")){toggle(item.file());return;}if(item.directory())navigate(item.file());else open(item.file(),false);});
        list.setOnItemLongClickListener((p,v,pos,id)->{if(section.equals("folders"))return true;toggle(visible.get(pos).file());return true;});
        actions=row();HorizontalScrollView as=new HorizontalScrollView(this);as.setHorizontalScrollBarEnabled(false);as.addView(actions);screen.addView(as);
        nav=row();String[] names={"Недавние","Папки","Корзина"}, secs={"recent","folders","trash"};for(int i=0;i<3;i++){String s=secs[i];TextView t=button(names[i],()->switchSection(s));t.setTag(s);t.setTextSize(12);t.setPadding(0,dp(16),0,dp(16));LinearLayout.LayoutParams navParams=new LinearLayout.LayoutParams(0,-2,1);navParams.setMargins(dp(3),dp(6),dp(3),dp(8));nav.addView(t,navParams);}screen.addView(nav);updateActions();refresh();
    }
    final ArrayList<Item> visible=new ArrayList<>();
    String folderTitle(File folder){
        if(folder.equals(root))return "Все папки телефона";
        if(folder.equals(new File(root,"DCIM")))return "Камера";
        if(folder.equals(new File(root,"Pictures")))return "Изображения";
        if(folder.equals(new File(root,"Download")))return "Загрузки";
        if(folder.equals(new File(root,"Movies")))return "Видео";
        if(folder.equals(new File(root,"Documents")))return "Документы";
        if(folder.equals(new File(root,"Music")))return "Музыка";
        if(folder.getName().equals("Screenshots"))return "Снимки экрана";
        return folder.getName();
    }
    void updateNavigation(){
        String activeSection=section.equals("storage")||section.equals("downloads")?"folders":section;
        for(int i=0;i<nav.getChildCount();i++){
            TextView tab=(TextView)nav.getChildAt(i);boolean on=activeSection.equals(tab.getTag());
            tab.setTextColor(on?ink:muted);tab.setBackground(shape(on?active:surface,14));
        }
    }
    String iconKind(Item item){
        if(section.equals("folders")){
            if(item.name().equals("Камера"))return "camera";
            if(item.name().equals("Изображения")||item.name().equals("Снимки экрана"))return "image";
            if(item.name().equals("Загрузки"))return "download";
            if(item.name().equals("Видео"))return "video";
            if(item.name().equals("Музыка"))return "music";
            if(item.name().equals("Документы"))return "document";
            return "folder";
        }
        if(item.directory())return "folder";
        String type=mime(new File(item.name()));
        if(type.startsWith("image/"))return "image";
        if(type.startsWith("video/"))return "video";
        if(type.startsWith("audio/"))return "music";
        if(item.name().toLowerCase(Locale.ROOT).endsWith(".zip"))return "zip";
        return "document";
    }
    View itemView(Item item){
        boolean hub=section.equals("folders");String kind=iconKind(item);
        boolean media=!hub&&!item.directory()&&(kind.equals("image")||kind.equals("video"));
        boolean compactMedia=media&&columns==3;
        FrameLayout tile=new FrameLayout(this){@Override protected void onMeasure(int widthSpec,int heightSpec){
            int width=MeasureSpec.getSize(widthSpec);int min=dp((int)((columns==3?172:208)*Math.max(1,getResources().getConfiguration().fontScale)));
            int height=compactMedia?width:Math.max(width,min);
            super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
        }};
        tile.setBackground(shape(selected.contains(item.file())?active:surface,16));
        LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(10),dp(10),dp(10),dp(10));
        ImageView icon=new ImageView(this);icon.setImageDrawable(new FileIcon(kind));icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setContentDescription(item.directory()?"Папка":"Файл");
        if(media){icon.setPadding(0,0,0,0);thumbnail(item.file(),icon);}
        else icon.setPadding(dp(12),dp(12),dp(12),dp(12));
        body.addView(icon,new LinearLayout.LayoutParams(-1,0,1));
        if(!compactMedia){
            TextView name=text(media?shortName(item.name()):item.name(),columns==3?12:15,ink);
            name.setTypeface(null,Typeface.BOLD);name.setMaxLines(media?1:2);name.setEllipsize(TextUtils.TruncateAt.END);name.setIncludeFontPadding(false);
            name.setPadding(0,dp(8),0,dp(5));body.addView(name,new LinearLayout.LayoutParams(-1,-2));
            TextView detail=text(item.detail(),columns==3?10:11,muted);detail.setMaxLines(2);detail.setEllipsize(TextUtils.TruncateAt.END);detail.setIncludeFontPadding(false);detail.setPadding(0,0,0,dp(3));body.addView(detail,new LinearLayout.LayoutParams(-1,-2));
        }
        tile.addView(body,new FrameLayout.LayoutParams(-1,-1));
        if(kind.equals("video")&&!hub){ImageView play=new ImageView(this);play.setImageDrawable(new FileIcon("play"));play.setBackground(shape(0xdd101713,24));play.setPadding(dp(8),dp(8),dp(8),dp(8));tile.addView(play,new FrameLayout.LayoutParams(dp(42),dp(42),Gravity.CENTER));}
        if(!hub){
            TextView menu=text(selected.contains(item.file())?"✓":"⋮",24,ink);menu.setGravity(Gravity.CENTER);menu.setBackground(shape(0xee25372d,12));menu.setContentDescription("Действия: "+item.name());
            FrameLayout.LayoutParams mp=new FrameLayout.LayoutParams(dp(40),dp(40),Gravity.TOP|Gravity.RIGHT);mp.setMargins(0,dp(4),dp(4),0);tile.addView(menu,mp);menu.setOnClickListener(v->{if(!selected.isEmpty())toggle(item.file());else context(item);});
        }
        return tile;
    }
    static String shortName(String name){return name.length()>18?name.substring(0,16)+"…":name;}
    void chooseColumns(){
        LinearLayout choices=row();choices.setPadding(dp(12),dp(12),dp(12),dp(12));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Вид").setView(choices).create();
        for(int value:new int[]{2,3}){TextView option=button(value+" в ряд",()->{columns=value;prefs.edit().putInt("columns",columns).apply();list.setNumColumns(columns);adapter.notifyDataSetChanged();dialog.dismiss();});LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,dp(64),1);params.setMargins(dp(5),0,dp(5),0);choices.addView(option,params);}
        dialog.show();
    }
    void toggle(File f){if(selected.contains(f))selected.remove(f);else selected.add(f);adapter.notifyDataSetChanged();updateActions();}
    void toggleAll(){if(section.equals("folders"))return;ArrayList<File> files=new ArrayList<>();for(Item i:visible)files.add(i.file());selected.toggleAll(files);adapter.notifyDataSetChanged();updateActions();}
    void updateActions(){
        actions.removeAllViews();boolean selecting=!selected.isEmpty();
        if(nav!=null){nav.setVisibility(selecting?View.GONE:View.VISIBLE);for(int i=0;i<nav.getChildCount();i++)nav.getChildAt(i).setEnabled(!selecting);}
        if(screen.getChildCount()>0){LinearLayout heading=(LinearLayout)screen.getChildAt(0);for(int i=1;i<heading.getChildCount();i++)heading.getChildAt(i).setEnabled(!selecting);}
        search.setEnabled(!selecting);filterBar.setEnabled(!selecting);for(int i=0;i<filterBar.getChildCount();i++)filterBar.getChildAt(i).setEnabled(!selecting);
        toolsBar.setVisibility(selecting||section.equals("folders")?View.GONE:View.VISIBLE);
        if(!selecting)return;
        boolean all=true;for(Item i:visible)if(!selected.contains(i.file()))all=false;
        addButton(actions,all?"Снять все, кроме первого":"Выбрать все",()->toggleAll());
        if(section.equals("trash")){addButton(actions,"Восстановить",()->restoreSelected());addButton(actions,"Удалить навсегда",()->deleteSelected());}
        else{
            addButton(actions,"Переместить",()->destination(true));
            addButton(actions,"Копировать",()->destination(false));
            addButton(actions,"ZIP",()->archive(new ArrayList<>(selected)));
            addButton(actions,"В корзину",()->deleteSelected());
            addButton(actions,"Отправить",()->share(new ArrayList<>(selected)));
        }
        addButton(actions,"Отмена · "+selected.size(),()->{selected.clear();adapter.notifyDataSetChanged();updateActions();});
    }
    void switchSection(String s){if(!selected.isEmpty())return;if(busy){toast("Дождитесь завершения операции");return;}section=s;if(s.equals("storage"))current=root;if(s.equals("downloads"))current=Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);selected.clear();search.setText("");refresh();}
    void navigate(File f){if(!selected.isEmpty())return;watchFolder(f);if(!f.isDirectory()){toast("Эта папка пока не создана");return;}current=f;section="storage";selected.clear();filter="all";search.setText("");refresh();}
    void up(){if(section.equals("storage")&&!current.equals(root)){navigate(current.getParentFile());}else switchSection("folders");}
    @Override public void onBackPressed(){if(busy){toast("Дождитесь завершения операции");return;}if(!selected.isEmpty()){selected.clear();adapter.notifyDataSetChanged();updateActions();}else if(section.equals("storage")&&!current.equals(root))up();else if(section.equals("storage")||section.equals("downloads"))switchSection("folders");else if(!section.equals("recent"))switchSection("recent");else super.onBackPressed();}
    void refresh(){refresh(false);}
    void refresh(boolean force){
        if(busy)return;
        boolean hub=section.equals("folders");updateNavigation();
        search.setVisibility(hub?View.GONE:View.VISIBLE);filterBar.setVisibility(hub?View.GONE:View.VISIBLE);toolsBar.setVisibility(hub?View.GONE:View.VISIBLE);
        title.setText(hub?"Папки":section.equals("recent")?"Недавние":section.equals("trash")?"Корзина":folderTitle(current));
        subtitle.setText(hub?"Быстрый доступ к вашим файлам":section.equals("recent")?"Новые файлы с момента обновления":section.equals("trash")?"Восстановление и удаление навсегда":current.getPath());
        empty.setText(section.equals("recent")?"Здесь появятся новые файлы\nУчёт начат с обновления 1.3":"Здесь пока нет файлов\nПопробуйте другой раздел или фильтр");
        if(!allowed()){items.clear();visible.clear();adapter.notifyDataSetChanged();return;}
        final String sec=section;final File dir=current;final int version=++generation;
        selected.clear();updateActions();
        String key=sec.equals("storage")||sec.equals("downloads")?dir.getPath():sec;
        List<Item> cached=sec.equals("recent")?recentCache:folderCache.get(key);
        boolean valid=sec.equals("recent")||Objects.equals(folderStamps.get(key),sec.equals("folders")?shortcutsStamp():sec.equals("trash")?trashRoot.lastModified():dir.lastModified());
        if(!force&&cached!=null&&valid){items.clear();items.addAll(cached);applyFilter();if(!sec.equals("recent")||(!recentDirty&&System.currentTimeMillis()-recentReadAt<60000))return;}
        else{items.clear();visible.clear();adapter.notifyDataSetChanged();status.setText("Чтение папки…");}
        if(sec.equals("recent"))status.setText(cached==null?"Чтение последних файлов…":"Проверка новых файлов…");
        worker.execute(()->{
            ArrayList<Item> result=new ArrayList<>();String error=null;
            try{
                if(sec.equals("folders"))readShortcuts(result);
                else if(sec.equals("recent"))recent(result,version,force);
                else if(sec.equals("trash")){
                    File[] entries=trashRoot.listFiles();if(entries!=null)for(File entry:entries){try{
                        Properties p=FileOps.trashInfo(entry);File data=new File(entry,"data");if(!data.exists())continue;
                        String name=new File(p.getProperty("path")).getName();long time=Long.parseLong(p.getProperty("time"));
                        String detail=data.isDirectory()?folderCount(data):fileKind(name)+" · "+size(data.length());
                        result.add(new Item(data,name,detail+"\nУдалён "+shortDate(time),time,entry));
                    }catch(Exception ignored){}}
                }else{
                    File[] files=dir.listFiles();if(files==null)throw new IOException("Папка недоступна или удалена");
                    for(File file:files){if(version!=generation)return;if(!excluded(file))result.add(item(file,file.lastModified()));}
                }
            }catch(Exception e){error=e.getMessage();}
            String message=error;
            runOnUiThread(()->{
                if(version!=generation||isFinishing())return;
                if(message==null){if(sec.equals("recent")){recentCache=new ArrayList<>(result);recentReadAt=System.currentTimeMillis();recentDirty=false;}
                    else{folderCache.put(key,new ArrayList<>(result));folderStamps.put(key,sec.equals("folders")?shortcutsStamp():sec.equals("trash")?trashRoot.lastModified():dir.lastModified());while(folderCache.size()>1&&(folderCache.size()>8||cachedItemCount()>20000)){String first=folderCache.keySet().iterator().next();folderCache.remove(first);folderStamps.remove(first);}}}
                items.clear();items.addAll(result);applyFilter();if(message!=null)status.setText(message);
            });
        });
    }
    int cachedItemCount(){int total=0;for(List<Item> value:folderCache.values())total+=value.size();return total;}
    long shortcutsStamp(){long stamp=0;for(String path:new String[]{"","DCIM","Pictures","Download","Movies","Documents","Music","Pictures/Screenshots","DCIM/Screenshots"})stamp=31*stamp+new File(root,path).lastModified();return stamp;}
    void readShortcuts(ArrayList<Item> result){
        File shots=new File(root,"Pictures/Screenshots");if(!shots.exists()&&new File(root,"DCIM/Screenshots").exists())shots=new File(root,"DCIM/Screenshots");
        String[] names={"Все папки телефона","Камера","Изображения","Загрузки","Видео","Документы","Музыка","Снимки экрана"};
        File[] folders={root,new File(root,"DCIM"),new File(root,"Pictures"),new File(root,"Download"),new File(root,"Movies"),new File(root,"Documents"),new File(root,"Music"),shots};
        for(int i=0;i<names.length;i++)result.add(new Item(folders[i],names[i],folders[i].isDirectory()?folderCount(folders[i]):"Пока нет файлов",0,null));
    }
    String folderCount(File folder){
        File[] children=folder.listFiles();if(children==null)return "Нет доступа";
        int files=0,dirs=0;for(File child:children)if(!excluded(child)){if(child.isDirectory())dirs++;else files++;}
        return quantity(files,"файл","файла","файлов")+(dirs>0?" · "+quantity(dirs,"подпапка","подпапки","подпапок"):"");
    }
    static String quantity(int count,String one,String few,String many){int last=count%10,lastTwo=count%100;return count+" "+(lastTwo>=11&&lastTwo<=14?many:last==1?one:last>=2&&last<=4?few:many);}
    static String shortDate(long time){return new SimpleDateFormat("dd.MM.yy",Locale.getDefault()).format(new Date(time));}
    static String fileKind(String name){int dot=name.lastIndexOf('.');return dot>=0&&dot<name.length()-1?name.substring(dot+1).toUpperCase(Locale.ROOT):"Файл без расширения";}
    boolean excluded(File f){return f.equals(trashRoot)||f.getName().startsWith(".fp-part-")||(!hidden&&f.isHidden());}
    Item item(File file,long time){return new Item(file,file.getName(),file.isDirectory()?folderCount(file):fileKind(file.getName())+" · "+size(file.length())+"\n"+shortDate(time),time,null);}
    void ensureRecentLoaded(){
        if(recentIndexLoaded)return;
        if(!prefs.getBoolean("recentMigratedV3",false)){new File(getFilesDir(),"recent-v2.bin").delete();getSharedPreferences("added",0).edit().clear().apply();prefs.edit().putBoolean("recentMigratedV3",true).apply();}
        try{recentIndex.load(new File(getFilesDir(),"recent-v3.bin"));}catch(IOException ignored){}recentIndexLoaded=true;
    }
    void newFilesChanged(){
        recentDirty=true;recentHandler.removeCallbacksAndMessages(null);
        recentHandler.postDelayed(()->{if(section.equals("recent")&&!busy&&selected.isEmpty()&&!isDestroyed())refresh();},700);
    }
    void watchFolder(File folder){
        if(!folder.isDirectory()||excludedPath(folder)||fileObservers.containsKey(folder.getPath())||fileObservers.size()>=128)return;
        FileObserver observer=new FileObserver(folder.getPath(),FileObserver.CREATE|FileObserver.MOVED_TO|FileObserver.CLOSE_WRITE){
            @Override public void onEvent(int event,String path){if(path==null)return;File file=new File(folder,path);
                if(file.isDirectory()){runOnUiThread(()->watchFolder(file));return;}
                if((event&FileObserver.CREATE)!=0){pendingCreates.add(file.getPath());return;}
                if((event&FileObserver.MOVED_TO)==0&&!((event&FileObserver.CLOSE_WRITE)!=0&&pendingCreates.remove(file.getPath())))return;
                if(worker.isShutdown())return;
                try{worker.execute(()->{if(!file.isFile()||excludedPath(file))return;ensureRecentLoaded();recentIndex.put(file.getPath(),System.currentTimeMillis());try{recentIndex.save(new File(getFilesDir(),"recent-v3.bin"));}catch(IOException ignored){}runOnUiThread(()->{recentCache=null;newFilesChanged();});});}catch(RejectedExecutionException ignored){}
            }
        };observer.startWatching();fileObservers.put(folder.getPath(),observer);
    }
    void recent(ArrayList<Item> result,int version,boolean force)throws IOException{
        ensureRecentLoaded();long lastId=prefs.getLong("recentLastIdV3",0);long nextId=lastId;
        Bundle args=new Bundle();args.putString(ContentResolver.QUERY_ARG_SQL_SELECTION,"_id > ? AND date_added >= ?");
        args.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,new String[]{Long.toString(lastId),Long.toString(recentStart/1000)});
        args.putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS,new String[]{"_id"});args.putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION,ContentResolver.QUERY_SORT_DIRECTION_ASCENDING);
        String[] projection={"_id","_data","date_added"};Cursor cursor;
        try{cursor=getContentResolver().query(MediaStore.Files.getContentUri("external"),projection,args,null);}
        catch(RuntimeException unsupported){cursor=getContentResolver().query(MediaStore.Files.getContentUri("external"),projection,"_id > ? AND date_added >= ?",new String[]{Long.toString(lastId),Long.toString(recentStart/1000)},"_id ASC");}
        try(Cursor c=cursor){if(c!=null)while(c.moveToNext()){
            if(version!=generation)return;nextId=Math.max(nextId,c.getLong(0));String path=c.getString(1);if(path==null)continue;File file=new File(path);
            if(file.isFile()&&!excludedPath(file)&&!recentIndex.contains(path))recentIndex.put(path,c.getLong(2)*1000);
        }}
        recentIndex.removeBefore(System.currentTimeMillis()-30L*24*60*60*1000);recentIndex.removeMissing();
        for(RecentIndex.Entry entry:recentIndex.latest()){File file=new File(entry.path());if(!excludedPath(file))result.add(item(file,entry.added()));}
        recentIndex.save(new File(getFilesDir(),"recent-v3.bin"));prefs.edit().putLong("recentLastIdV3",nextId).apply();
    }
    boolean excludedPath(File file){String path=file.getPath();if(path.startsWith(trashRoot.getPath()+File.separator))return true;if(!hidden){File f=file;while(f!=null&&!f.equals(root)){if(f.isHidden())return true;f=f.getParentFile();}}return excluded(file);}
    void applyFilter(){if(filterBar==null)return;if(section.equals("folders")){visible.clear();visible.addAll(items);adapter.notifyDataSetChanged();status.setText("Выберите папку · "+columns+" блока в ряд");return;}for(int j=0;j<filterBar.getChildCount();j++){TextView tab=(TextView)filterBar.getChildAt(j);boolean active=filter.equals(tab.getTag());tab.setBackground(shape(active?this.active:control,14));tab.setTextColor(active?ink:muted);}visible.clear();for(Item i:items){String m=mime(new File(i.name()));boolean match=i.directory()||switch(filter){case "image"->m.startsWith("image/");case "video"->m.startsWith("video/");case "file"->!i.directory()&&!m.startsWith("image/")&&!m.startsWith("video/");default->true;};if(match&&i.name().toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))visible.add(i);}Comparator<Item> c=section.equals("recent")||section.equals("trash")||sort.equals("date")?Comparator.comparingLong(Item::date).reversed():sort.equals("size")?Comparator.<Item>comparingLong(Item::bytes).reversed():Comparator.comparing(Item::name,String.CASE_INSENSITIVE_ORDER);if(!section.equals("recent")&&!section.equals("trash"))c=Comparator.<Item,Boolean>comparing(i->!i.directory()).thenComparing(c);visible.sort(c);adapter.notifyDataSetChanged();status.setText(visible.size()+" объектов"+(section.equals("recent")?" · новые добавления":""));}
    static String mime(File f){String n=f.getName();int p=n.lastIndexOf('.');String ext=p<0?"":n.substring(p+1).toLowerCase(Locale.ROOT);String m=MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);return m==null?"application/octet-stream":m;}
    static String size(long b){if(b<1024)return b+" Б";if(b<1024*1024)return String.format(Locale.US,"%.1f КБ",b/1024.0);if(b<1024L*1024*1024)return String.format(Locale.US,"%.1f МБ",b/1048576.0);return String.format(Locale.US,"%.2f ГБ",b/1073741824.0);}
    static String date(long ms){return new SimpleDateFormat("dd.MM.yyyy HH:mm",Locale.getDefault()).format(new Date(ms));}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    interface Work {void run()throws Exception;}
    void operation(String name,Work job){if(busy){toast("Уже выполняется операция");return;}generation++;busy=true;ProgressDialog progress=new ProgressDialog(this);progress.setMessage(name);progress.setCancelable(false);progress.show();worker.execute(()->{String error=null;try{job.run();}catch(Exception e){error=e.getMessage();}String e=error;runOnUiThread(()->{busy=false;if(isDestroyed())return;progress.dismiss();if(e!=null)new AlertDialog.Builder(this).setTitle("Операция остановлена").setMessage(e+"\n\nУже обработанные файлы сохранены. Обновите список и проверьте результат.").setPositiveButton("Понятно",null).show();else toast("Готово");folderCache.clear();folderStamps.clear();recentCache=null;recentDirty=true;refresh(true);});});}
    void input(String title,String initial,java.util.function.Consumer<String> action){EditText field=new EditText(this);field.setSingleLine(true);field.setText(initial);field.setSelectAllOnFocus(true);AlertDialog d=new AlertDialog.Builder(this).setTitle(title).setView(field).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();d.setOnShowListener(v->d.getButton(-1).setOnClickListener(b->{String n=field.getText().toString().trim();try{FileOps.validName(n);d.dismiss();action.accept(n);}catch(Exception e){field.setError(e.getMessage());}}));d.show();}
    void newFolder(){if(!section.equals("storage")&&!section.equals("downloads")){toast("Сначала откройте папку в памяти телефона");return;}File dest=current;input("Новая папка","Новая папка",name->operation("Создание…",()->{if(!new File(dest,name).mkdir())throw new IOException("Папка существует или нет доступа");}));}
    void sortDialog(){new AlertDialog.Builder(this).setTitle("Сортировка").setItems(new String[]{"По имени","По дате: сначала новые","По размеру: сначала большие"},(d,w)->{sort=new String[]{"name","date","size"}[w];applyFilter();}).show();}
    void context(Item i){if(section.equals("trash")){selected.clear();selected.add(i.file());updateActions();adapter.notifyDataSetChanged();return;}ArrayList<String> options=new ArrayList<>(List.of("Открыть","Открыть с помощью…","Выбрать","Отправить","Копировать","Переместить","Переименовать","Информация","Архивировать ZIP","В корзину"));if(i.name().toLowerCase(Locale.ROOT).endsWith(".zip"))options.add("Распаковать ZIP");new AlertDialog.Builder(this).setTitle(i.name()).setItems(options.toArray(new String[0]),(d,w)->{File f=i.file();switch(w){case 0->{if(f.isDirectory())navigate(f);else open(f,false);}case 1->open(f,true);case 2->toggle(f);case 3->share(List.of(f));case 4,5->{selected.clear();selected.add(f);updateActions();destination(w==5);}case 6->input("Переименовать",f.getName(),n->operation("Переименование…",()->FileOps.move(f,new File(f.getParentFile(),n))));case 7->info(f);case 8->archive(List.of(f));case 9->{selected.clear();selected.add(f);deleteSelected();}case 10->extract(f);}}).show();}
    void info(File f){String details="Путь: "+f.getPath()+"\nТип: "+(f.isDirectory()?"Папка":mime(f))+"\nРазмер: "+(f.isDirectory()?"содержимое не подсчитано":size(f.length()))+"\nИзменён: "+date(f.lastModified())+"\nЧтение: "+f.canRead()+" • Запись: "+f.canWrite();new AlertDialog.Builder(this).setTitle(f.getName()).setMessage(details).setPositiveButton("Закрыть",null).show();}
    List<Item> selectedItems(){ArrayList<Item> r=new ArrayList<>();for(Item i:items)if(selected.contains(i.file()))r.add(i);return r;}
    void deleteSelected(){List<Item> batch=selectedItems();boolean trash=section.equals("trash");new AlertDialog.Builder(this).setTitle(trash?"Удалить навсегда?":"Переместить в корзину?").setMessage(batch.size()+" объектов. "+(trash?"Восстановление будет невозможно.":"Можно восстановить из корзины. Автоматической очистки нет.")).setNegativeButton("Отмена",null).setPositiveButton(trash?"Удалить навсегда":"В корзину",(d,w)->operation("Обработка файлов…",()->{for(Item i:batch){if(trash)FileOps.delete(i.trash());else{FileOps.trash(i.file(),trashRoot);scan(i.file());}}})).show();}
    void restoreSelected(){List<Item> batch=selectedItems();operation("Восстановление…",()->{for(Item i:batch)scan(FileOps.restore(i.trash()));});}
    void scan(File f){android.media.MediaScannerConnection.scanFile(this,new String[]{f.getPath()},null,null);}
    void destination(boolean move){ArrayList<File> sources=new ArrayList<>(selected);pickFolder(root,dest->operation(move?"Перемещение…":"Копирование…",()->{for(File f:sources){File target=new File(dest,f.getName());if(move)FileOps.move(f,target);else FileOps.copy(f,target);scan(target);if(move)scan(f);}}));}
    void pickFolder(File folder,java.util.function.Consumer<File> accept){
        File[] folders=folder.listFiles(f->f.isDirectory()&&!excluded(f));if(folders==null){toast("Нет доступа к папке");return;}
        Arrays.sort(folders,Comparator.comparing(File::getName,String.CASE_INSENSITIVE_ORDER));
        BaseAdapter foldersAdapter=new BaseAdapter(){
            public int getCount(){return folders.length+1;}public Object getItem(int index){return index==0?folder:folders[index-1];}public long getItemId(int index){return index;}
            public View getView(int index,View old,ViewGroup parent){LinearLayout card=row();card.setPadding(dp(12),dp(8),dp(12),dp(8));card.setMinimumHeight(dp(56));card.setBackground(shape(surface,12));
                ImageView icon=new ImageView(MainActivity.this);icon.setImageDrawable(new FileIcon("folder"));card.addView(icon,new LinearLayout.LayoutParams(dp(32),dp(32)));
                TextView name=text(index==0?"На уровень выше":folders[index-1].getName(),16,ink);name.setPadding(dp(12),0,0,0);name.setMaxLines(2);card.addView(name,new LinearLayout.LayoutParams(0,-2,1));return card;}
        };
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Куда: "+folder.getPath()).setAdapter(foldersAdapter,(d,index)->{if(index==0)pickFolder(folder.equals(root)?root:folder.getParentFile(),accept);else pickFolder(folders[index-1],accept);})
            .setNegativeButton("Отмена",null).setPositiveButton("Выбрать эту папку",(d,w)->accept.accept(folder)).create();
        dialog.show();dialog.getListView().setDivider(new android.graphics.drawable.ColorDrawable(bg));dialog.getListView().setDividerHeight(dp(8));
    }
    void archive(List<File> sources){File parent=sources.get(0).getParentFile();input("Имя ZIP-архива","Архив.zip",name->operation("Создание ZIP…",()->{File out=new File(parent,name.toLowerCase(Locale.ROOT).endsWith(".zip")?name:name+".zip");FileOps.zip(sources,out);scan(out);}));}
    void extract(File f){pickFolder(f.getParentFile(),parent->input("Новая папка для распаковки",f.getName().replaceFirst("(?i)\\.zip$",""),name->operation("Распаковка ZIP…",()->{File out=new File(parent,name);FileOps.unzip(f,out);scan(out);})));}
    void share(List<File> files){for(File f:files)if(f.isDirectory()){toast("Чтобы отправить папку, сначала создайте ZIP");return;}if(files.isEmpty())return;Intent in=new Intent(files.size()==1?Intent.ACTION_SEND:Intent.ACTION_SEND_MULTIPLE);String type=mime(files.get(0));for(File f:files)if(!mime(f).equals(type))type="*/*";in.setType(type);ArrayList<Uri> uris=new ArrayList<>();for(File f:files)uris.add(ShareProvider.uri(this,f));if(files.size()==1)in.putExtra(Intent.EXTRA_STREAM,uris.get(0));else in.putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris);ClipData clip=ClipData.newRawUri("Файлы",uris.get(0));for(int i=1;i<uris.size();i++)clip.addItem(new ClipData.Item(uris.get(i)));in.setClipData(clip);in.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);try{startActivity(Intent.createChooser(in,"Отправить файлы"));}catch(Exception e){toast("Нет приложений для отправки");}}
    String viewerKey(File f){String m=mime(f);return m.startsWith("image/")?"viewer:image":m.startsWith("video/")?"viewer:video":"viewer:"+m;}
    void open(File f,boolean choose){
        if(f.isDirectory()){navigate(f);return;}
        if(f.getName().toLowerCase(Locale.ROOT).endsWith(".zip")&&!choose){
            new AlertDialog.Builder(this).setTitle(f.getName()).setItems(new String[]{"Распаковать","Открыть в другом приложении"},(d,w)->{if(w==0)extract(f);else open(f,true);}).show();return;
        }
        if(!choose&&mime(f).startsWith("image/")&&!prefs.getBoolean("externalPhotos",false)){showPhoto(f);return;}
        ViewerLauncher.open(this,prefs,worker,f,viewerKey(f),choose);
    }
    void settings(){String[] options={"Просмотр фото и действия","Просмотр видео: выбрать приложение","Приложения для документов","Сбросить все приложения просмотра",hidden?"Скрыть скрытые файлы":"Показать скрытые файлы","Выбрать все / оставить первый","О приложении и доступе"};new AlertDialog.Builder(this).setTitle("Настройки").setItems(options,(d,w)->{switch(w){case 0->photoSettings();case 1->chooseDefault("video/*","viewer:video");case 2->documentSettings();case 3->{var ed=prefs.edit();for(String k:prefs.getAll().keySet())if(k.startsWith("viewer:"))ed.remove(k);ed.putBoolean("externalPhotos",false).apply();toast("Выбор сброшен");}case 4->{hidden=!hidden;prefs.edit().putBoolean("hidden",hidden).apply();folderCache.clear();recentCache=null;refresh(true);}case 5->toggleAll();case 6->new AlertDialog.Builder(this).setTitle("File Pocket 1.3").setMessage("Локальный файловый менеджер, без рекламы и Интернета.\n\nАрхивы: создание и распаковка ZIP. RAR/7z открываются внешним приложением.\n\nНедавние: только новые добавления после обновления 1.3, за 30 дней. Старый список намеренно очищен, без приблизительных дат создания.\n\nКорзина хранится в .FilePocketTrash. Не удаляйте эту папку вручную. При совпадении имени восстановление останавливается, сохраняя обе копии.\n\nЗакрытые папки Android и системные файлы недоступны без root.").setPositiveButton("Понятно",null).show();}}).show();}
    void documentSettings(){String[] names={"PDF","Word (.docx)","Word (.doc)","Excel (.xlsx)","Текст (.txt)","Архивы RAR","Архивы 7z","Сбросить выбор для документов"};String[] types={"application/pdf","application/vnd.openxmlformats-officedocument.wordprocessingml.document","application/msword","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","text/plain","application/vnd.rar","application/x-7z-compressed"};new AlertDialog.Builder(this).setTitle("Тип документа").setItems(names,(d,w)->{if(w<types.length)chooseDefault(types[w],"viewer:"+types[w]);else{var ed=prefs.edit();for(String k:prefs.getAll().keySet())if(k.startsWith("viewer:")&&!k.equals("viewer:image")&&!k.equals("viewer:video"))ed.remove(k);ed.apply();toast("Выбор сброшен");}}).show();}
    void chooseDefault(String type,String key){ViewerLauncher.settings(this,prefs,type,key);}
    void photoSettings(){
        new AlertDialog.Builder(this).setTitle("Просмотр фото")
            .setSingleChoiceItems(new String[]{"Встроенный: листание, масштаб и действия","Внешнее приложение: экран просмотра файла"},prefs.getBoolean("externalPhotos",false)?1:0,(dialog,which)->{
                prefs.edit().putBoolean("externalPhotos",which==1).apply();dialog.dismiss();
                if(which==1)chooseDefault("image/*","viewer:image");
            }).setNeutralButton("Открыть галерею целиком",(d,w)->ViewerLauncher.launchGallery(this,prefs))
            .setNegativeButton("Отмена",null).show();
    }
    void showPhoto(File file){
        ArrayList<File> photos=new ArrayList<>();for(Item item:visible)if(!item.directory()&&mime(new File(item.name())).startsWith("image/"))photos.add(item.file());
        if(!photos.contains(file))photos.add(file);if(photoViewer!=null)photoViewer.dialog.dismiss();
        photoViewer=new PhotoViewer(this,photos,photos.indexOf(file));
    }
    void thumbnail(File file,ImageView view){
        String key=file.getPath()+":"+file.lastModified();view.setTag(key);
        android.graphics.Bitmap cached=thumbCache.get(key);if(cached!=null){view.setImageBitmap(cached);return;}
        thumbnails.execute(()->{try{
            if(mime(file).startsWith("video/")){
                android.media.MediaMetadataRetriever retriever=new android.media.MediaMetadataRetriever();android.graphics.Bitmap frame=null;
                try{retriever.setDataSource(file.getPath());if(Build.VERSION.SDK_INT>=27)frame=retriever.getScaledFrameAtTime(-1,android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC,320,320);else{frame=retriever.getFrameAtTime();if(frame!=null){float ratio=Math.min(1,320f/Math.max(frame.getWidth(),frame.getHeight()));android.graphics.Bitmap small=android.graphics.Bitmap.createScaledBitmap(frame,Math.max(1,(int)(frame.getWidth()*ratio)),Math.max(1,(int)(frame.getHeight()*ratio)),true);if(small!=frame)frame.recycle();frame=small;}}}finally{retriever.release();}
                if(frame!=null){thumbCache.put(key,frame);android.graphics.Bitmap result=frame;runOnUiThread(()->{if(key.equals(view.getTag())&&!isDestroyed())view.setImageBitmap(result);});}return;
            }
            android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();options.inJustDecodeBounds=true;android.graphics.BitmapFactory.decodeFile(file.getPath(),options);
            options.inSampleSize=1;while(options.outWidth/options.inSampleSize>160||options.outHeight/options.inSampleSize>160)options.inSampleSize*=2;
            options.inJustDecodeBounds=false;options.inPreferredConfig=android.graphics.Bitmap.Config.RGB_565;
            android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeFile(file.getPath(),options);
            if(bitmap!=null){thumbCache.put(key,bitmap);runOnUiThread(()->{if(key.equals(view.getTag())&&!isDestroyed())view.setImageBitmap(bitmap);});}
        }catch(Exception ignored){} });
    }
    @Override protected void onDestroy(){recentHandler.removeCallbacksAndMessages(null);for(FileObserver observer:fileObservers.values())observer.stopWatching();if(photoViewer!=null)photoViewer.dialog.dismiss();if(mediaObserver!=null)getContentResolver().unregisterContentObserver(mediaObserver);generation++;worker.shutdown();thumbnails.shutdownNow();super.onDestroy();}
}
