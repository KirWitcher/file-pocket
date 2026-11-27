package dev.kiril.files;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.widget.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.Executor;

/** Routes a document to an app, allowing that app to resolve its correct VIEW activity. */
final class ViewerLauncher {
    record App(String packageName, String label) {}

    static void launchGallery(Activity activity, android.content.SharedPreferences prefs) {
        String pkg=packageName(prefs.getString("viewer:image",null));
        Intent launcher=pkg==null?null:activity.getPackageManager().getLaunchIntentForPackage(pkg);
        if(launcher==null)launcher=Intent.makeMainSelectorActivity(Intent.ACTION_MAIN,Intent.CATEGORY_APP_GALLERY);
        try{activity.startActivity(launcher.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
        catch(ActivityNotFoundException|SecurityException error){Toast.makeText(activity,"Не удалось запустить галерею. Выберите приложение в настройках просмотра фото.",Toast.LENGTH_LONG).show();}
    }

    static String packageName(String saved) {
        if (saved == null || saved.isEmpty()) return null;
        // Version 1.0 stored a particular activity. Keep the app but discard that activity.
        int slash = saved.indexOf('/');
        return slash < 0 ? saved : saved.substring(0, slash);
    }

    static Uri mediaUri(Activity activity, File file) {
        String type = MainActivity.mime(file);
        Uri collection = type.startsWith("image/") ? MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                : type.startsWith("video/") ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : null;
        if (collection != null) {
            try (Cursor cursor = activity.getContentResolver().query(collection,
                    new String[]{MediaStore.MediaColumns._ID}, MediaStore.MediaColumns.DATA + " = ?",
                    new String[]{file.getAbsolutePath()}, null)) {
                if (cursor != null && cursor.moveToFirst())
                    return ContentUris.withAppendedId(collection, cursor.getLong(0));
            } catch (RuntimeException ignored) { /* Unindexed files use the read-only provider. */ }
        }
        return ShareProvider.uri(activity, file);
    }

    static Intent viewIntent(File file, Uri uri) {
        Intent intent = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, MainActivity.mime(file))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.setClipData(ClipData.newRawUri(file.getName(), uri));
        return intent;
    }

    static List<App> apps(Activity activity, Intent intent) {
        TreeMap<String, App> unique = new TreeMap<>();
        for (ResolveInfo info : activity.getPackageManager().queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)) {
            if (!info.activityInfo.exported || !info.activityInfo.enabled) continue;
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(activity.getPackageName())) continue;
            String label = info.activityInfo.applicationInfo.loadLabel(activity.getPackageManager()).toString();
            unique.put(pkg, new App(pkg, label));
        }
        ArrayList<App> result = new ArrayList<>(unique.values());
        result.sort(Comparator.comparing(App::label, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    static boolean launch(Activity activity, Intent base, String pkg) {
        try {
            activity.startActivity(new Intent(base).setPackage(pkg));
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(activity, "Выбранное приложение не может открыть этот тип файла. Выберите другое.", Toast.LENGTH_LONG).show();
            return false;
        }
    }

    static void open(Activity activity, android.content.SharedPreferences prefs, Executor worker,
                     File file, String key, boolean forceChooser) {
        worker.execute(() -> {
            Uri uri = mediaUri(activity, file);
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                Intent intent = viewIntent(file, uri);
                if (!forceChooser) {
                    String pkg = packageName(prefs.getString(key, null));
                    if (pkg != null) {
                        if (launch(activity, intent, pkg)) return;
                        // Keep the user's preference if it temporarily cannot handle this file.
                    } else {
                        ResolveInfo defaultApp = activity.getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
                        if (defaultApp != null) {
                            String resolvedPackage = defaultApp.activityInfo.packageName;
                            boolean concrete = apps(activity, intent).stream().anyMatch(a -> a.packageName().equals(resolvedPackage));
                            if (concrete && launch(activity, intent, resolvedPackage)) return;
                        }
                    }
                }
                choose(activity, prefs, intent, key);
            });
        });
    }

    static void choose(Activity activity, android.content.SharedPreferences prefs, Intent intent, String key) {
        List<App> available = apps(activity, intent);
        if (available.isEmpty()) {
            new AlertDialog.Builder(activity).setTitle("Нет приложения для этого файла")
                    .setMessage("Установите просмотрщик, поддерживающий этот формат.").setPositiveButton("Понятно", null).show();
            return;
        }
        LinearLayout box = new LinearLayout(activity); box.setOrientation(LinearLayout.VERTICAL);
        CheckBox always = new CheckBox(activity); always.setText("Всегда открывать в этом приложении"); box.addView(always);
        String[] labels = available.stream().map(a -> a.label() + "\n" + a.packageName()).toArray(String[]::new);
        ListView list = new ListView(activity);
        list.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1, labels)); box.addView(list);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Выберите приложение")
                .setView(box).setNegativeButton("Отмена", null).create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            String pkg = available.get(position).packageName();
            if (launch(activity, intent, pkg)) {
                if (always.isChecked()) prefs.edit().putString(key, pkg).apply();
                dialog.dismiss();
            }
        });
        dialog.show();
    }

    static void settings(Activity activity, android.content.SharedPreferences prefs, String type, String key) {
        Intent intent = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://dev.kiril.files.share/example"), type);
        List<App> available = apps(activity, intent);
        String[] labels = new String[available.size() + 1];
        labels[0] = "Использовать выбор Android / спрашивать";
        for (int i = 0; i < available.size(); i++) labels[i + 1] = available.get(i).label() + "\n" + available.get(i).packageName();
        String saved = packageName(prefs.getString(key, null));
        int checked = 0;
        for (int i = 0; i < available.size(); i++) if (available.get(i).packageName().equals(saved)) checked = i + 1;
        new AlertDialog.Builder(activity).setTitle("Приложение просмотра")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    if (which == 0) prefs.edit().remove(key).apply();
                    else prefs.edit().putString(key, available.get(which - 1).packageName()).apply();
                    dialog.dismiss();
                }).setNegativeButton("Отмена", null).show();
    }
}
