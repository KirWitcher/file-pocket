package dev.kiril.files;

import java.io.*;
import java.util.*;

/** Bounded persistent recent-file index; never traverses directories. */
public final class RecentIndex {
    public record Entry(String path, long added) {}
    private final int limit;
    private final Map<String,Entry> entries = new HashMap<>();
    public RecentIndex(int limit) { this.limit=limit; }
    public void put(String path,long added) { entries.put(path,new Entry(path,added)); }
    public void removeBefore(long cutoff){entries.values().removeIf(entry->entry.added()<cutoff);}
    public boolean contains(String path) { return entries.containsKey(path); }
    public List<Entry> latest() {
        ArrayList<Entry> result=new ArrayList<>(entries.values());
        result.sort(Comparator.comparingLong(Entry::added).reversed().thenComparing(Entry::path));
        if(result.size()>limit) result.subList(limit,result.size()).clear();
        entries.clear();for(Entry e:result)entries.put(e.path(),e);
        return result;
    }
    public void removeMissing() { entries.values().removeIf(e->!new File(e.path()).isFile()); }
    public void load(File store) throws IOException {
        if(!store.exists())return;
        HashMap<String,Entry> loaded=new HashMap<>();
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(store)))) {
            if(in.readInt()!=0x46505232)throw new IOException("Invalid recent index");
            int count=in.readInt();if(count<0||count>limit)throw new IOException("Invalid index size");
            for(int i=0;i<count;i++){String p=in.readUTF();long time=in.readLong();loaded.put(p,new Entry(p,time));}
        }
        entries.clear();entries.putAll(loaded);
    }
    public void save(File store) throws IOException {
        List<Entry> values=latest();File tmp=new File(store.getPath()+".tmp");
        try {
            try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
                out.writeInt(0x46505232);out.writeInt(values.size());
                for(Entry e:values){out.writeUTF(e.path());out.writeLong(e.added());}
            }
            java.nio.file.Files.move(tmp.toPath(),store.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } finally {if(tmp.exists())tmp.delete();}
    }
}
