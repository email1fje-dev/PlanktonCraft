# PlanktonCraft

## ساخت jar
با هر پوش، GitHub Actions همه jar ها را در بخش Releases می‌گذارد.

## نصب (Paper 1.21.8، جاوا 21)
1. هر ۷ فایل jar را در پوشه plugins بریز.
2. server.properties:
   online-mode=false
   enforce-secure-profile=false
3. spigot.yml: مقدار commands.log را false کن (وگرنه رمزها در لاگ ثبت می‌شوند).
4. سرور را ری‌استارت کن. دنیاهای lobby، lobby_smp، lobby_town، smp و town خودکار ساخته می‌شوند.
5. در کنسول: op <name>  و  rank <name> owner
   قبل از عمومی شدن سرور، خودت با همان اسم رجیستر کن.

## دستورها
/register /login /lobby /balance /pay
SMP: /smp /spawn /rtp /sethome /home /shop /sell /ah /ah sell <price> /bounty <player> <amount>
Town: /town join | leave  (حداقل ۲ بازیکن)
چت: /msg /r
مدیریت: /ban /unban /kick /mute /unmute
