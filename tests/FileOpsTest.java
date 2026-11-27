import dev.kiril.files.FileOps;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
public class FileOpsTest {
    static int checks=0;
    static void check(boolean b) {checks++;if(!b)throw new AssertionError("Check "+checks);}
    interface Action {void run() throws Exception;}
    static void rejects(Action a)throws Exception {boolean rejected=false;try{a.run();}catch(IOException e){rejected=true;}check(rejected);}
    public static void main(String[] args)throws Exception {
        File root=Files.createTempDirectory("filepocket-test-").toFile();
        try {
            File source=new File(root,"source");check(source.mkdir());File a=new File(source,"текст.txt");Files.writeString(a.toPath(),"Привет, мир");
            File copy=new File(root,"copy");FileOps.copy(source,copy);check(Files.readString(new File(copy,a.getName()).toPath()).equals("Привет, мир"));
            rejects(()->FileOps.copy(source,copy));rejects(()->FileOps.copy(source,new File(source,"inside")));check(a.exists());
            File zip=new File(root,"test.zip");FileOps.zip(List.of(source),zip);File extracted=new File(root,"unpacked");FileOps.unzip(zip,extracted);check(Files.readString(new File(extracted,"source/текст.txt").toPath()).equals("Привет, мир"));
            rejects(()->FileOps.unzip(zip,extracted));rejects(()->FileOps.zip(List.of(source),new File(source,"self.zip")));
            File trash=new File(root,"trash");File entry=FileOps.trash(a,trash);check(!a.exists());check(new File(entry,"data").exists());Files.writeString(a.toPath(),"новый");rejects(()->FileOps.restore(entry));check(Files.readString(a.toPath()).equals("новый"));check(new File(entry,"data").exists());FileOps.delete(a);FileOps.restore(entry);check(Files.readString(a.toPath()).equals("Привет, мир"));check(!entry.exists());
            File malicious=new File(root,"bad.zip");try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(malicious))){out.putNextEntry(new ZipEntry("../escape.txt"));out.write(1);out.closeEntry();}rejects(()->FileOps.unzip(malicious,new File(root,"bad")));check(!new File(root,"escape.txt").exists());check(!new File(root,"bad").exists());
            File fake=new File(root,"fake.zip");Files.writeString(fake.toPath(),"not a zip");rejects(()->FileOps.unzip(fake,new File(root,"fake")));check(!new File(root,"fake").exists());
            File duplicate=new File(root,"conflict.zip");try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(duplicate))){out.putNextEntry(new ZipEntry("a"));out.write(1);out.closeEntry();out.putNextEntry(new ZipEntry("./a"));out.write(2);out.closeEntry();}rejects(()->FileOps.unzip(duplicate,new File(root,"conflict")));check(!new File(root,"conflict").exists());
            File moved=new File(root,"moved");FileOps.move(copy,moved);check(moved.exists()&&!copy.exists());
            rejects(()->FileOps.validName("../x"));rejects(()->FileOps.validName(".."));
            check(Arrays.stream(root.listFiles()).noneMatch(f->f.getName().startsWith(".fp-part-")));
            System.out.println("PASS: "+checks+" filesystem safety checks");
        } finally {FileOps.delete(root);}
    }
}
