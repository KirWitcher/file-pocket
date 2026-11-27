package dev.kiril.files;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public final class FileOps {
    private FileOps() {}
    public static void validName(String name) throws IOException {
        if (name.trim().isEmpty() || name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\\") || name.indexOf(0)>=0) throw new IOException("Недопустимое имя");
    }
    public static boolean inside(File child, File parent) throws IOException {
        return child.getCanonicalPath().startsWith(parent.getCanonicalPath()+File.separator);
    }
    public static void copy(File source, File target) throws IOException {
        if (target.exists()) throw new IOException("Уже существует: " + target.getName());
        if (source.getCanonicalFile().equals(target.getCanonicalFile()) || inside(target, source)) throw new IOException("Нельзя поместить папку внутрь себя");
        File staging = new File(target.getParentFile(), ".fp-part-"+UUID.randomUUID());
        try { copyRaw(source, staging); Files.move(staging.toPath(), target.toPath()); }
        finally { if(staging.exists()) delete(staging); }
    }
    private static void copyRaw(File source, File target) throws IOException {
        if(Files.isSymbolicLink(source.toPath())) throw new IOException("Символические ссылки не поддерживаются");
        if(source.isDirectory()) {
            if(!target.mkdir()) throw new IOException("Не удалось создать папку");
            File[] children=source.listFiles(); if(children==null) throw new IOException("Нет доступа: "+source);
            for(File f:children) copyRaw(f,new File(target,f.getName()));
        } else Files.copy(source.toPath(),target.toPath());
        target.setLastModified(source.lastModified());
    }
    public static void move(File source, File target) throws IOException {
        if(target.exists()) throw new IOException("Уже существует: "+target.getName());
        if(source.getCanonicalFile().equals(target.getCanonicalFile()) || inside(target,source)) throw new IOException("Неверная папка назначения");
        if(!source.renameTo(target)) { copy(source,target); delete(source); }
    }
    public static void delete(File f) throws IOException {
        if(f.isDirectory() && !Files.isSymbolicLink(f.toPath())) {
            File[] children=f.listFiles(); if(children==null) throw new IOException("Нет доступа: "+f);
            for(File c:children) delete(c);
        }
        if(!f.delete()) throw new IOException("Не удалось удалить: "+f.getName());
    }
    public static File trash(File source, File trashRoot) throws IOException {
        if(!trashRoot.isDirectory() && !trashRoot.mkdirs()) throw new IOException("Корзина недоступна");
        File entry=new File(trashRoot,UUID.randomUUID().toString());
        if(!entry.mkdir()) throw new IOException("Не удалось создать запись корзины");
        Properties p=new Properties(); p.setProperty("path",source.getAbsolutePath()); p.setProperty("time",Long.toString(System.currentTimeMillis()));
        try {
            try(OutputStream out=new FileOutputStream(new File(entry,"info"))) {p.store(out,null);}
            move(source,new File(entry,"data")); return entry;
        } catch(IOException e) { if(!new File(entry,"data").exists()) delete(entry); throw e; }
    }
    public static Properties trashInfo(File entry) throws IOException {
        Properties p=new Properties(); try(InputStream in=new FileInputStream(new File(entry,"info"))) {p.load(in);} return p;
    }
    public static File restore(File entry) throws IOException {
        File dest=new File(trashInfo(entry).getProperty("path"));
        if(!dest.getParentFile().isDirectory() && !dest.getParentFile().mkdirs()) throw new IOException("Папка восстановления недоступна");
        move(new File(entry,"data"),dest); delete(entry); return dest;
    }
    public static void zip(List<File> sources,File target) throws IOException {
        if(target.exists()) throw new IOException("Архив уже существует");
        for(File f:sources) if(inside(target,f)) throw new IOException("Сохраните архив вне выбранной папки");
        File tmp=new File(target.getParentFile(),".fp-part-"+UUID.randomUUID());
        try {
            try(ZipOutputStream out=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
                for(File f:sources) zipEntry(out,f,f.getName());
            }
            Files.move(tmp.toPath(),target.toPath());
        } finally {if(tmp.exists()) delete(tmp);}
    }
    private static void zipEntry(ZipOutputStream out,File file,String name) throws IOException {
        if(Files.isSymbolicLink(file.toPath())) throw new IOException("Символическая ссылка");
        ZipEntry e=new ZipEntry(name+(file.isDirectory()?"/":"")); e.setTime(file.lastModified()); out.putNextEntry(e);
        if(!file.isDirectory()) {try(InputStream in=new BufferedInputStream(new FileInputStream(file))) {byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);}}
        out.closeEntry();
        if(file.isDirectory()) {File[] cs=file.listFiles(); if(cs==null) throw new IOException("Нет доступа"); for(File c:cs) zipEntry(out,c,name+"/"+c.getName());}
    }
    public static void unzip(File archive,File target) throws IOException {
        if(target.exists()) throw new IOException("Папка уже существует");
        try(ZipFile validated=new ZipFile(archive)) { validated.size(); }
        File tmp=new File(target.getParentFile(),".fp-part-"+UUID.randomUUID());
        if(!tmp.mkdir()) throw new IOException("Нет доступа к папке");
        try {
            long total=0; int count=0;
            try(ZipInputStream in=new ZipInputStream(new BufferedInputStream(new FileInputStream(archive)))) {
                ZipEntry e; byte[] buffer=new byte[65536];
                while((e=in.getNextEntry())!=null) {
                    if(++count>100000) throw new IOException("Слишком много файлов в архиве");
                    File dest=new File(tmp,e.getName());
                    if(!inside(dest,tmp) || e.getName().contains("\\")) throw new IOException("Небезопасный путь в архиве");
                    if(e.isDirectory()) {if(!dest.isDirectory() && !dest.mkdirs()) throw new IOException("Ошибка создания папки");}
                    else {
                        if(!dest.getParentFile().isDirectory() && !dest.getParentFile().mkdirs()) throw new IOException("Ошибка создания папки");
                        if(dest.exists()) throw new IOException("Повторяющееся имя в архиве");
                        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(dest))) {
                            int n; while((n=in.read(buffer))!=-1) {total+=n; if(total>20L*1024*1024*1024 || tmp.getUsableSpace()<16*1024*1024) throw new IOException("Недостаточно места или архив больше 20 ГБ"); out.write(buffer,0,n);}
                        }
                        if(e.getTime()>0) dest.setLastModified(e.getTime());
                    }
                    in.closeEntry();
                }
            }
            Files.move(tmp.toPath(),target.toPath());
        } finally {if(tmp.exists()) delete(tmp);}
    }
}
