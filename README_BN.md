# ZYNORA v11 — Owner & Family Profile Backup — Android 10+

এটি Android Studio-তে খোলার জন্য সোর্স প্রজেক্ট; APK নয়।

## Profile (অ্যাপের মধ্যে আগে থেকেই যুক্ত)
- Owner: আবু বকর ইমন
- স্ত্রী: সোনালী শেখ; মেয়ে: ইনিয়া শেখ আজমিরী
- বাবা: মরহুম রহিম শেখ; মা: ফারজানা বেগম আলো
- ছোট ভাই: জোনায়েদ শেখ
- ছোট মা: শিমু বেগম; তাঁর বাড়ি শান্তিনগর
- খালাতো বোন: সাদিয়া জান্নাত মিম ও ইয়াসফা নূর
- মামাতো বোন: আদিতা
- নিজের ঠিকানা: গ্রাম গোয়ালগুননী, ডাকঘর রিকাবী বাজার, মুন্সিগঞ্জ সদর, মুন্সিগঞ্জ, পোস্ট কোড ১৫০১
- নানিবাড়ি: বাসতলা — মরহুম জান শরীফ মোল্লার বাসা
- শ্বশুরবাড়ি: কালিন্দিপাড়া
- NID নম্বর, barcode বা ID card image সংরক্ষণ করা হয়নি।

## নতুন: Encrypted Profile Backup Export / Import
- অ্যাপের Owner & Family Directory অংশে Export এবং Import বোতাম আছে।
- Export করলে Android file picker-এ `ZYNORA_Profile_Backup.zyn` নামে ফাইল সংরক্ষণ করা যায়।
- Export-এর আগে কমপক্ষে ৮ অক্ষরের password দিতে হবে।
- Backup AES-256-GCM encryption এবং PBKDF2-HMAC-SHA256 key derivation (150,000 iterations) ব্যবহার করে।
- নতুন ফোনে একই ZYNORA অ্যাপ ইনস্টল করে Import চাপো, backup ফাইল বেছে নিয়ে একই password দাও।
- Backup ফাইল Drive/USB/নিজের নিরাপদ জায়গায় কপি করে নতুন ফোনে নেওয়া যাবে।
- Password হারালে backup decrypt করা যাবে না; password অন্য কারও সঙ্গে শেয়ার কোরো না।
- Import করা profile JSON encrypted file থেকে যাচাই করে app-private storage-এ রাখা হয় এবং পরবর্তী profile voice/text উত্তর ও পরবর্তী backup export-এ imported তথ্য ব্যবহার করা হয়।

## v11 সংশোধন
- Import করা profile এখন directory-র voice/text উত্তরে এবং পরবর্তী export backup-এ ব্যবহৃত হয়।
- ফাইল ডিলিটের ক্ষেত্রে ফাইল বেছে নেওয়ার পর দ্বিতীয়বার স্পষ্ট confirmation না দিলে কিছু মুছবে না।

## Multi-device / security
- minSdk 29: Android 10 বা তার পরের সংস্করণে ইনস্টলের জন্য কনফিগার করা।
- প্রতিটি ফোনে আলাদা করে সেই ফোনের PIN/Pattern/Password এবং biometric সেট করতে হবে; biometric এক ফোন থেকে অন্য ফোনে কপি হয় না।
- ফোনের PIN অন্য কেউ জানলে বা তার biometric ওই ফোনে enrolled থাকলে সেও আনলক করতে পারে।
- Voice recognition বক্তার পরিচয় যাচাই করে না।
- Android 13+ এ reminder notification permission লাগে। File picker দিয়ে ফাইল নির্বাচন হয়; broad storage permission লাগে না।
- ব্যক্তিগত APK অন্যকে দিলে সে তার নিজের ফোনের lock পেরিয়ে অ্যাপের embedded family তথ্য দেখতে পারবে। তাই APK কেবল নিজের নিয়ন্ত্রণে থাকা ফোনে ব্যবহার করো।
- সাধারণ Android app uninstall পুরোপুরি আটকাতে পারে না।

## Build
- minSdk 29, compileSdk 35, targetSdk 35
- versionCode 11, versionName 11.0
- Android Studio/Gradle build এবং বাস্তব ফোনে পরীক্ষা এই পরিবেশে করা হয়নি। তাই এটি source project, tested APK নয়।
- Gradle wrapper নেই; Android Studio দিয়ে Gradle project হিসেবে open/build করতে হবে।

## সীমাবদ্ধতা
- এটি পূর্ণ conversational AI নয়; স্থানীয় keyword-based বাংলা/ইংরেজি command এবং profile উত্তর দেয়।
- Cloud sync নেই; নতুন ফোনে একই APK install করা বা encrypted backup import করা প্রয়োজন।
