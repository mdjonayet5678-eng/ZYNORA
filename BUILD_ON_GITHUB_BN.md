# ZYNORA v11 APK build ও পরীক্ষা (সহজ নির্দেশনা)

এই ZIP-এ `.github/workflows/android-build.yml` যোগ করা হয়েছে। v11-এ imported profile ব্যবহার এবং delete confirmation যোগ করা হয়েছে। এটি GitHub Actions-এ Android SDK ও Gradle সেট করে Debug APK বানানোর চেষ্টা করবে এবং APK-কে Artifact হিসেবে দেবে। এটি এখনো build-success বা ফোনে tested নয়।

## একবার APK বানানোর ধাপ
1. GitHub-এ নিজের account খুলে **New repository** তৈরি করো (Public করার দরকার নেই; Private রাখো)।
2. এই ZIP extract করে ভেতরের `ZYNORA_v6` ফোল্ডারের সব ফাইল ও `.github` ফোল্ডার repository-র root-এ upload করো। `.github` লুকানো ফোল্ডার—এটিও upload করতে হবে।
3. GitHub repository-তে **Actions** tab খোলো। প্রথমবার workflow চালানোর অনুমতি চাইলে Allow করো।
4. বাম পাশে **Build ZYNORA APK** workflow বেছে **Run workflow** চাপো।
5. কাজ শেষ হলে সবুজ Success না হওয়া পর্যন্ত অপেক্ষা করো। লাল Failed হলে সেটি build হয়নি; error log দেখতে হবে।
6. সফল হলে ওই run-এর নিচে **Artifacts** থেকে `ZYNORA-debug-apk` নামের artifact download করো। ZIP খুললে `app-debug.apk` পাবে।
7. APK নিজের Android ফোনে কপি করে খোলো। Android জিজ্ঞেস করলে শুধু নিজের ডাউনলোড করা ফাইলের জন্য install permission দাও। অচেনা APK install কোরো না।

## ফোনে হাতে-কলমে পরীক্ষা
- প্রথমে নিজের ফোনের স্ক্রিন লক চালু আছে কি না দেখো; ZYNORA খুলে biometric/device credential prompt আসে কি না পরীক্ষা করো। Cancel করলে সুরক্ষিত অংশে ঢুকতে না পারা উচিত।
- Family Directory-তে প্রতিটি নাম ও ঠিকানা মিলিয়ে দেখো।
- Export: ৮+ অক্ষরের একটি password দিয়ে `.zyn` backup তৈরি করো।
- Restore: backup ফাইলটি অন্য ফোনে কপি করে একই APK-তে Import করো; একই password দিলে profile ফিরে আসা উচিত। ভুল password দিলে import ব্যর্থ হওয়া উচিত।
- Reminder permission চাইলে Android 13+ এ প্রয়োজনমতো অনুমতি দাও; reminder তৈরি করে notification আসে কি না দেখো।
- বাংলা voice command-এ কেবল সমর্থিত command কাজ করে কি না পরীক্ষা করো। Voice-কে মালিক শনাক্তকরণ হিসেবে ধরবে না।
- Android 10, 11, 12, 13, 14, 15—যে সংস্করণগুলোতে সমর্থন দাবি করা হচ্ছে, প্রতিটি সংস্করণে আলাদা বাস্তব ফোন/এমুলেটরে পরীক্ষা দরকার। এক ফোনে পরীক্ষা করলেই সব সংস্করণ যাচাই হয় না।

## জরুরি সীমা
GitHub Actions build ব্যর্থ হলে log ছাড়া APK নেই। Build সফল হলেও সেটি Debug APK; নিরাপত্তা, backup/restore, biometric, voice, notification ও Android 10–15 compatibility বাস্তব ডিভাইসে আলাদা করে পরীক্ষা করতে হবে।
