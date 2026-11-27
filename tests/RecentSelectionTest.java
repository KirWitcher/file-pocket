import dev.kiril.files.RecentIndex;
import dev.kiril.files.SelectionSet;
import dev.kiril.files.FileOps;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class RecentSelectionTest {
    static int checks;
    static void check(boolean result){checks++;if(!result)throw new AssertionError("Check "+checks);}
    public static void main(String[] args)throws Exception{
        SelectionSet<String> selection=new SelectionSet<>();
        selection.add("second");selection.toggleAll(List.of("first","second","third"));
        check(selection.size()==3);selection.toggleAll(List.of("first","second","third"));
        check(selection.equals(Set.of("second")));
        selection.toggleAll(List.of("first","second","third"));check(selection.size()==3);
        selection.toggleAll(List.of("third","first"));check(selection.equals(Set.of("second")));
        selection.clear();selection.toggleAll(List.of("only"));check(selection.equals(Set.of("only")));
        selection.toggleAll(List.of("only"));check(selection.equals(Set.of("only")));
        selection.toggleAll(List.of());check(selection.size()==1);

        File directory=Files.createTempDirectory("fp-recent-").toFile();
        try{
            RecentIndex index=new RecentIndex(500);
            for(int i=0;i<100000;i++)index.put("/sample/"+i,i);
            List<RecentIndex.Entry> latest=index.latest();check(latest.size()==500);check(latest.get(0).added()==99999);check(latest.get(499).added()==99500);
            index.put("/sample/99999",1);latest=index.latest();check(latest.size()==500);check(latest.get(0).added()==99998);check(latest.get(499).added()==1);
            File cache=new File(directory,"recent.bin");index.save(cache);
            RecentIndex reloaded=new RecentIndex(500);reloaded.load(cache);check(reloaded.latest().equals(latest));check(cache.length()<50000);
            Files.write(cache.toPath(),new byte[]{1,2,3});boolean rejected=false;try{reloaded.load(cache);}catch(IOException expected){rejected=true;}check(rejected);check(reloaded.latest().equals(latest));
            RecentIndex disk=new RecentIndex(500);File f=new File(directory,"document.txt");Files.writeString(f.toPath(),"test");disk.put(f.getPath(),123);disk.put(new File(directory,"missing.txt").getPath(),456);disk.removeMissing();check(disk.latest().size()==1);check(disk.contains(f.getPath()));
            FileOps.delete(f);disk.removeMissing();check(disk.latest().isEmpty());
            disk.save(new File(directory,"empty.bin"));RecentIndex empty=new RecentIndex(500);empty.load(new File(directory,"empty.bin"));check(empty.latest().isEmpty());
            RecentIndex changes=new RecentIndex(Integer.MAX_VALUE);
            for(int i=0;i<1500;i++)changes.put("new/"+i,1000+i);
            check(changes.latest().size()==1500);changes.removeBefore(2000);
            check(changes.latest().size()==500);check(changes.latest().get(499).added()==2000);
            changes.save(new File(directory,"changes.bin"));RecentIndex restoredChanges=new RecentIndex(Integer.MAX_VALUE);restoredChanges.load(new File(directory,"changes.bin"));check(restoredChanges.latest().equals(changes.latest()));
            changes.removeBefore(3000);check(changes.latest().isEmpty());
            System.out.println("PASS: "+checks+" selection and bounded recent-cache checks (100,000 synthetic records)");
        }finally{FileOps.delete(directory);}
    }
}
