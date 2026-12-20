(() => {
    const dictionary = new Map([
        ...`
Inventory Management System|د موجودۍ مدیریت سیستم|سیستم مدیریت موجودی
Inventory Dashboard|د موجودۍ داشبورډ|داشبورد موجودی
Dashboard|داشبورډ|داشبورد
Inventory|موجودي|موجودی
Products|محصولات|محصولات
Warehouse Inventory|د ګدام موجودي|موجودی انبار
Product Batches|د محصول بستې|بسته‌های محصول
Stock Transfers|د توکو لېږد|انتقال کالا
Damaged Products|زیانمن محصولات|محصولات آسیب‌دیده
Sales & Purchases|پلور او پېرود|فروش و خرید
Sales Orders|د پلور فرمایشونه|سفارش‌های فروش
Purchase Orders|د پېرود فرمایشونه|سفارش‌های خرید
Customer Returns|د پېرودونکو بېرته سپارنې|برگشتی مشتریان
Supplier Returns|عرضه کوونکو ته بېرته سپارنه|برگشت به تأمین‌کننده
Daily Operations|ورځني عملیات|عملیات روزانه
Management|مدیریت|مدیریت
Shops|دوکانونه|فروشگاه‌ها
Suppliers|عرضه کوونکي|تأمین‌کنندگان
Customers|پېرودونکي|مشتریان
Employee List|د کارکوونکو لېست|فهرست کارمندان
Administrators|مدیران|مدیران
Finance|مالي چارې|امور مالی
Discounts|تخفیفونه|تخفیف‌ها
Profit & Loss|ګټه او تاوان|مفاد و ضرر
Expenses|لګښتونه|مصارف
Payroll|معاشونه|معاشات
Notifications|خبرتیاوې|اعلان‌ها
Sign out|وتل|خروج
Dark mode|تیاره بڼه|حالت تاریک
Switch to light mode|روښانه بڼې ته واوړه|تغییر به حالت روشن
Switch to dark mode|تیارې بڼې ته واوړه|تغییر به حالت تاریک
Language|ژبه|زبان
Welcome Page|د ښه راغلاست پاڼه|صفحۀ خوش‌آمدگویی
Welcome to|ښه راغلاست|خوش آمدید به
Our System|زموږ سیستم|سیستم ما
Customer|پېرودونکی|مشتری
Employee|کارکوونکی|کارمند
Admin|مدیر|مدیر
Administrator|مدیر|مدیر
Explore products and shopping|محصولات وګورئ او پېرود وکړئ|محصولات را ببینید و خرید کنید
Access your employee account|خپل کاري حساب ته ننوځئ|به حساب کارمندی خود وارد شوید
Manage and control the system|سیستم اداره کړئ|سیستم را مدیریت کنید
Admin Login|د مدیر ننوتل|ورود مدیر
Employee Login|د کارکوونکي ننوتل|ورود کارمند
Customer Login & Signup|د پېرودونکي ننوتل او نوم‌لیکنه|ورود و ثبت‌نام مشتری
Login|ننوتل|ورود
Sign In|ننوتل|ورود
Sign Up|نوم‌لیکنه|ثبت‌نام
Create Account|حساب جوړ کړئ|ایجاد حساب
Register|نوم‌لیکنه|ثبت‌نام
Username|کارن‌نوم|نام کاربری
Admin Username|د مدیر کارن‌نوم|نام کاربری مدیر
Employee Username|د کارکوونکي کارن‌نوم|نام کاربری کارمند
Password|پټنوم|رمز عبور
Confirm Password|پټنوم تایید کړئ|تأیید رمز عبور
Customer Name|د پېرودونکي نوم|نام مشتری
Phone|ټیلیفون|تلفن
Email|برېښنالیک|ایمیل
Address|پته|آدرس
Address(Afghanistan,kabul,Darlaman)|پته (افغانستان، کابل، دارالامان)|آدرس (افغانستان، کابل، دارالامان)
Sign in to manage the entire system|د سیستم د ادارې لپاره ننوځئ|برای مدیریت سیستم وارد شوید
Sign in to access your workspace|خپل کاري ځای ته ننوځئ|برای دسترسی به فضای کاری وارد شوید
Welcome Admin!|مدیر ته ښه راغلاست!|مدیر گرامی، خوش آمدید!
Welcome Employee!|کارکوونکي ته ښه راغلاست!|کارمند گرامی، خوش آمدید!
Welcome Back!|بیا ښه راغلاست!|خوش برگشتید!
Welcome!|ښه راغلاست!|خوش آمدید!
Employee Workspace|د کارکوونکي کاري ځای|فضای کاری کارمند
Don’t have an account?|حساب نه لرئ؟|حساب ندارید؟
Don't have an account?|حساب نه لرئ؟|حساب ندارید؟
Already have an account?|له مخکې حساب لرئ؟|از قبل حساب دارید؟
Account created. Sign in.|حساب جوړ شو. ننوځئ.|حساب ایجاد شد. وارد شوید.
Loading…|په پورته کېدو دی…|در حال بارگذاری…
No records found.|هیڅ ریکارډ ونه موندل شو.|هیچ رکوردی یافت نشد.
No records found for today.|د نن ورځې ریکارډ ونه موندل شو.|برای امروز رکوردی یافت نشد.
No sales history found.|د پلور تاریخچه ونه موندل شوه.|سابقۀ فروش یافت نشد.
Search|لټون|جستجو
Search products|محصولات ولټوئ|جستجوی محصولات
Search warehouse products|د ګدام محصولات ولټوئ|جستجوی محصولات انبار
Search by name|په نوم ولټوئ|جستجو بر اساس نام
Name|نوم|نام
Product|محصول|محصول
Product Details|د محصول جزئیات|جزئیات محصول
Product ID|د محصول پېژندشمېره|شمارۀ محصول
Category|کټګوري|دسته‌بندی
All categories|ټولې کټګورۍ|همه دسته‌بندی‌ها
Select a category|کټګوري وټاکئ|دسته‌بندی را انتخاب کنید
Shop|دوکان|فروشگاه
All shops|ټول دوکانونه|همه فروشگاه‌ها
Status|حالت|وضعیت
All statuses|ټول حالتونه|همه وضعیت‌ها
In stock|شته|موجود
Low stock|کمه موجودي|موجودی کم
Out of stock|موجودي ختمه ده|ناموجود
Not sellable|د پلور وړ نه دی|غیر قابل فروش
Not stocked|موجودي نه ده ثبت شوې|موجودی ثبت نشده
Depleted|ختم شوی|تمام‌شده
All Batches|ټولې بستې|همه بسته‌ها
Batches|بستې|بسته‌ها
Locations|ځایونه|مکان‌ها
Pricing|بیې|قیمت‌ها
Settings|امستنې|تنظیمات
Stock Settings|د موجودۍ امستنې|تنظیمات موجودی
Back to Products|محصولاتو ته بېرته|بازگشت به محصولات
Warehouse|ګدام|انبار
Warehouse Stock|د ګدام موجودي|موجودی انبار
Shop Stock|د دوکان موجودي|موجودی فروشگاه
Total Stock|ټوله موجودي|موجودی کل
Total Inventory|ټوله موجودي|موجودی کل
Total Products|ټول محصولات|کل محصولات
Total Shops|ټول دوکانونه|کل فروشگاه‌ها
Total Suppliers|ټول عرضه کوونکي|کل تأمین‌کنندگان
Low Stock (Shops)|کمه موجودي (دوکانونه)|موجودی کم (فروشگاه‌ها)
Low-Stock Alerts (All Locations)|د کمې موجودۍ خبرتیاوې (ټول ځایونه)|هشدارهای کمبود موجودی (همه مکان‌ها)
Stock Alerts (All Locations)|د موجودۍ خبرتیاوې (ټول ځایونه)|هشدارهای موجودی (همه مکان‌ها)
Inventory Status (Shops)|د موجودۍ حالت (دوکانونه)|وضعیت موجودی (فروشگاه‌ها)
Each product tracked at a retail shop is counted once across all shops.|په دوکانونو کې هر ثبت شوی محصول یو ځل شمېرل کېږي.|هر محصول ثبت‌شده در فروشگاه‌ها یک‌بار شمارش می‌شود.
Alerts are counted per location, including warehouses and zero stock.|خبرتیاوې د هر ځای لپاره جلا شمېرل کېږي، د ګدامونو او صفر موجودۍ په ګډون.|هشدارها برای هر مکان جدا، به‌شمول انبار و موجودی صفر، شمرده می‌شوند.
View all stock alerts →|د موجودۍ ټولې خبرتیاوې وګورئ|مشاهدۀ تمام هشدارهای موجودی
Quick Actions|چټک کارونه|عملیات سریع
Revenue Today|د نن عاید|عواید امروز
Sales Today|د نن پلور|فروش امروز
Net Profit Today|د نن خالصه ګټه|مفاد خالص امروز
Sales Overview (Last 7 Days)|د پلور لنډیز (تېرې ۷ ورځې)|خلاصۀ فروش (۷ روز گذشته)
Today's Transactions|د نن ورځې معاملې|معاملات امروز
Today's Transactions Summary|د نن معاملو لنډیز|خلاصۀ معاملات امروز
Download Word|Word ښکته کړئ|دریافت Word
Download Excel|Excel ښکته کړئ|دریافت Excel
View details|جزئیات وګورئ|مشاهدۀ جزئیات
Close|تړل|بستن
Cancel|لغوه کول|لغو
Save|خوندي کول|ذخیره
Edit|سمون|ویرایش
Delete|ړنګول|حذف
Remove|لرې کول|حذف
Add line|کرښه زیاته کړئ|افزودن ردیف
Add account|حساب زیات کړئ|افزودن حساب
Edit account|حساب سم کړئ|ویرایش حساب
Reset password|پټنوم بیا وټاکئ|بازنشانی رمز عبور
Edit product|محصول سم کړئ|ویرایش محصول
Delete product|محصول ړنګ کړئ|حذف محصول
Delete stock record|د موجودۍ ریکارډ ړنګ کړئ|حذف رکورد موجودی
Add stock|موجودي زیاته کړئ|افزودن موجودی
Restock|موجودي پوره کړئ|تکمیل موجودی
Print receipt|رسید چاپ کړئ|چاپ رسید
More actions|نور کارونه|عملیات بیشتر
Quantity|مقدار|مقدار
Choose quantity|مقدار وټاکئ|انتخاب مقدار
Unit|واحد|واحد
Choose a unit|واحد وټاکئ|واحد را انتخاب کنید
Select a product|محصول وټاکئ|محصول را انتخاب کنید
Optional|اختیاري|اختیاری
Unlimited|نامحدود|نامحدود
Current Stock|اوسنۍ موجودي|موجودی فعلی
Maximum Stock|اعظمي موجودي|حداکثر موجودی
Warehouse Maximum Stock|د ګدام اعظمي موجودي|حداکثر موجودی انبار
Remaining Capacity|پاتې ظرفیت|ظرفیت باقی‌مانده
Sellable Quantity|د پلور وړ مقدار|مقدار قابل فروش
Low Stock Alert|د کمې موجودۍ خبرتیا|هشدار کمبود موجودی
Low Stock Alarm|د کمې موجودۍ حد|حد هشدار موجودی
Low Stock Alert at destination|په مقصد کې د کمې موجودۍ خبرتیا|هشدار کمبود موجودی در مقصد
Alarm|د خبرتیا حد|حد هشدار
Expiry Date|د ختمېدو نېټه|تاریخ انقضا
Earliest Expiry Date|د ختمېدو نږدې نېټه|نزدیک‌ترین تاریخ انقضا
Location|ځای|مکان
Source Shop|سرچینه دوکان|فروشگاه مبدأ
Destination Shop|مقصد دوکان|فروشگاه مقصد
Destination Warehouse|مقصد ګدام|انبار مقصد
Reason|دلیل|دلیل
Notes|یادښتونه|یادداشت‌ها
Order products|د فرمایش محصولات|محصولات سفارش
Purchase Items|د پېرود توکي|اقلام خرید
New transfer|نوی لېږد|انتقال جدید
Complete transfer|لېږد بشپړ کړئ|تکمیل انتقال
New sales order|د پلور نوی فرمایش|سفارش فروش جدید
New purchase order|د پېرود نوی فرمایش|سفارش خرید جدید
Purchase a new product|نوی محصول وپېرئ|خرید محصول جدید
Sales order|د پلور فرمایش|سفارش فروش
Purchase order|د پېرود فرمایش|سفارش خرید
Sale|پلور|فروش
Purchase|پېرود|خرید
Payment|تادیه|پرداخت
Order payment|د فرمایش تادیه|پرداخت سفارش
Paid|تادیه شوی|پرداخت‌شده
Paid Amount|تادیه شوی مبلغ|مبلغ پرداخت‌شده
Balance|پاتې حساب|باقی‌مانده
Due Date|ټاکلې نېټه|تاریخ سررسید
Cash|نغدي|نقدی
Credit|پور|نسیه
Subtotal|فرعي مجموعه|جمع فرعی
Total|ټولټال|مجموع
Amount|مبلغ|مبلغ
Reference|حواله|مرجع
Type|ډول|نوع
Time|وخت|زمان
Details|جزئیات|جزئیات
Actions|کړنې|عملیات
Supplier|عرضه کوونکی|تأمین‌کننده
Cost|لګښت|هزینه
Purchase Cost|د پېرود لګښت|هزینۀ خرید
Sale Price|د پلور بیه|قیمت فروش
Price|بیه|قیمت
Discount|تخفیف|تخفیف
Recorded By|ثبت کوونکی|ثبت‌کننده
Created By|جوړوونکی|ایجادکننده
Created At|د جوړېدو وخت|زمان ایجاد
Received At|د ترلاسه کولو وخت|زمان دریافت
Cancelled At|د لغوه کېدو وخت|زمان لغو
Completed At|د بشپړېدو وخت|زمان تکمیل
Item Count|د توکو شمېر|تعداد اقلام
Daily|ورځنی|روزانه
Monthly|میاشتنی|ماهانه
Yearly|کلنی|سالانه
Revenue|عاید|عواید
Cost of Sold Items|د پلورل شوو توکو لګښت|هزینۀ کالاهای فروخته‌شده
Cost of Sold Items (COGS)|د پلورل شوو توکو لګښت (COGS)|هزینۀ کالاهای فروخته‌شده (COGS)
Gross Profit|ناخالصه ګټه|مفاد ناخالص
Operating Expenses|عملیاتي لګښتونه|مصارف عملیاتی
Net Profit|خالصه ګټه|مفاد خالص
Net Loss|خالص تاوان|ضرر خالص
Net Profit / Loss|خالصه ګټه یا تاوان|مفاد یا ضرر خالص
Damage / Loss|زیان یا تاوان|آسیب یا ضرر
Expenses after Gross Profit|له ناخالصې ګټې وروسته لګښتونه|مصارف پس از مفاد ناخالص
Profit & Loss Summary|د ګټې او تاوان لنډیز|خلاصۀ مفاد و ضرر
Profit Trend|د ګټې بهیر|روند مفاد
Profit trend metric|د ګټې د بهیر شاخص|شاخص روند مفاد
Revenue vs. Cost & Profit|د عاید، لګښت او ګټې پرتله|مقایسۀ عواید، هزینه و مفاد
Key Terms (Explanation)|مهم اصطلاحات (تشریح)|اصطلاحات کلیدی (توضیح)
Description|تشریح|شرح
Report date|د راپور نېټه|تاریخ گزارش
Cart|ټوکرۍ|سبد خرید
My orders|زما فرمایشونه|سفارش‌های من
My account|زما حساب|حساب من
Add to cart|ټوکرۍ ته زیات کړئ|افزودن به سبد
Place order|فرمایش ثبت کړئ|ثبت سفارش
Complete sale|پلور بشپړ کړئ|تکمیل فروش
Confirm received stock|ترلاسه شوې موجودي تایید کړئ|تأیید دریافت موجودی
Cancel order|فرمایش لغوه کړئ|لغو سفارش
Mark sent|د لېږل شوي په توګه نښه کړئ|علامت‌گذاری به‌عنوان ارسال‌شده
Income from completed sales.|د بشپړ شوي پلور عاید.|عواید فروش‌های تکمیل‌شده.
Purchase cost of the items sold.|د پلورل شوو توکو د پېرود لګښت.|هزینۀ خرید کالاهای فروخته‌شده.
Revenue minus cost of sold items.|عاید منفي د پلورل شوو توکو لګښت.|عواید منهای هزینۀ کالاهای فروخته‌شده.
Costs of running the business.|د کاروبار د چلولو لګښتونه.|مصارف ادارۀ کسب‌وکار.
Gross profit minus operating expenses and damage. A negative result is a net loss.|ناخالصه ګټه منفي عملیاتي لګښتونه او زیان. منفي پایله خالص تاوان دی.|مفاد ناخالص منهای مصارف عملیاتی و آسیب. نتیجۀ منفی ضرر خالص است.
Damaged Items|زیانمن توکي|اقلام آسیب‌دیده
Not set|نه دی ټاکل شوی|تعیین نشده
Back|بېرته|بازگشت
Pending|په تمه|در انتظار
Completed|بشپړ شوی|تکمیل‌شده
Cancelled|لغوه شوی|لغوشده
Received|ترلاسه شوی|دریافت‌شده
Active|فعال|فعال
Inactive|غیر فعال|غیرفعال
Expired|وخت تېر|منقضی‌شده
Please select your account type to continue|د دوام لپاره د حساب ډول وټاکئ|برای ادامه نوع حساب خود را انتخاب کنید
Manage employees, customers, products, suppliers, inventory and all system operations.|کارکوونکي، پېرودونکي، محصولات، عرضه کوونکي، موجودي او د سیستم چارې مدیریت کړئ.|کارمندان، مشتریان، محصولات، تأمین‌کنندگان، موجودی و عملیات سیستم را مدیریت کنید.
Access your assigned tasks and manage daily business operations.|خپلو ټاکل شوو دندو ته لاسرسی ومومئ او ورځنۍ چارې اداره کړئ.|به وظایف محول‌شده دسترسی پیدا کنید و عملیات روزانه را مدیریت کنید.
We are happy to have you with us again. If you need anything, we are here to help.|ستاسې بیا راتګ ته خوشحاله یو. که مرستې ته اړتیا لرئ، موږ دلته یو.|از بازگشت شما خوشحالیم. برای کمک در خدمت شما هستیم.
We're delighted to have you here. Create your customer account and enjoy shopping.|ښه راغلاست. د پېرودونکي حساب جوړ کړئ او پېرود پیل کړئ.|خوش آمدید. حساب مشتری خود را بسازید و خرید را آغاز کنید.
Correct unit|واحد سم کړئ|اصلاح واحد
Select a batch|بسته وټاکئ|انتخاب بسته
Source Location|د سرچینې ځای|مکان مبدأ
Destination|مقصد|مقصد
Stock Source|د موجودۍ سرچینه|منبع موجودی
Stock source or correction|د موجودۍ سرچینه یا سمون|منبع یا اصلاح موجودی
Packages|بستې|بسته‌ها
Category deleted.|کټګوري ړنګه شوه.|دسته‌بندی حذف شد.
Payment recorded.|تادیه ثبت شوه.|پرداخت ثبت شد.
Due date updated.|ټاکلې نېټه بدله شوه.|تاریخ سررسید به‌روزرسانی شد.
Customer return recorded.|بېرته سپارنه ثبت شوه.|برگشتی مشتری ثبت شد.
Add category|کټګوري زیاته کړئ|افزودن دسته‌بندی
Delete category|کټګوري ړنګه کړئ|حذف دسته‌بندی
Parent Category|اصلي کټګوري|دسته‌بندی والد
Minimum Stock|لږترلږه موجودي|حداقل موجودی
Purchase price|د پېرود بیه|قیمت خرید
Amount AFN|مبلغ (افغانۍ)|مبلغ (افغانی)
AFN|افغانۍ|افغانی
Transfer|لېږد|انتقال
Stock transfer|د موجودۍ لېږد|انتقال موجودی
Shop fulfillment|د دوکان له لارې د فرمایش پوره کول|تکمیل سفارش از فروشگاه
Supplier debts|عرضه کوونکو ته پاتې پورونه|بدهی به تأمین‌کنندگان
Customer debtors|د پېرودونکو پاتې پورونه|بدهی مشتریان
Total outstanding: {0}|ټول پاتې پور: {0}|مجموع بدهی باقی‌مانده: {0}
Due Status|د سررسېد حالت|وضعیت سررسید
Items Purchased|پېرودل شوي توکي|اقلام خریداری‌شده
Order Id|د فرمایش شمېره|شمارۀ سفارش
Not due yet|د تادیې نېټه لا نه ده رسېدلې|هنوز سررسید نشده
Overdue|د تادیې له نېټې اوښتی|سررسید گذشته
Active Batch|فعاله بسته|بستۀ فعال
Batch Id|د بستې شمېره|شمارۀ بسته
Low Stock Limit|د کمې موجودۍ حد|حد کمبود موجودی
Maximum stock must be positive. Leave it blank for Unlimited.|اعظمي موجودي باید له صفره لوړه وي. د نامحدودې موجودۍ لپاره خانه تشه پرېږدئ.|حداکثر موجودی باید مثبت باشد. برای موجودی نامحدود، خانه را خالی بگذارید.
Total: {0} · Paid: {1} · Balance: {2}|ټولټال: {0} · ورکړل شوی: {1} · پاتې: {2}|مجموع: {0} · پرداخت‌شده: {1} · باقی‌مانده: {2}
Total: {0} · Paid: {1} · Balance: {2} · Cash balance recorded on receipt.|ټولټال: {0} · ورکړل شوی: {1} · پاتې: {2} · پاتې نغدي حساب د توکو د ترلاسه کولو پر مهال ثبتېږي.|مجموع: {0} · پرداخت‌شده: {1} · باقی‌مانده: {2} · باقی‌ماندۀ نقدی هنگام دریافت کالا ثبت می‌شود.
{0} per package (optional)|په هره بسته کې {0} (اختیاري)|{0} در هر بسته (اختیاری)
Suggested sale price: {0}|وړاندیز شوې د پلور بیه: {0}|قیمت پیشنهادی فروش: {0}
Loss Warning. Your selling price is lower than the purchase cost. Purchase Price: {0} · Sale Price: {1} · Loss per unit: {2}|د تاوان خبرتیا: د پلور بیه د پېرود له بیې ټیټه ده. د پېرود بیه: {0} · د پلور بیه: {1} · د هر واحد تاوان: {2}|هشدار ضرر: قیمت فروش کمتر از قیمت خرید است. قیمت خرید: {0} · قیمت فروش: {1} · ضرر هر واحد: {2}
Selling price must be at least the purchase cost.|د پلور بیه باید لږترلږه د پېرود له لګښت سره برابره وي.|قیمت فروش باید دست‌کم برابر هزینۀ خرید باشد.
Enter a valid quantity and package size to calculate the total.|د مجموعې د حساب لپاره سم مقدار او د بستې اندازه ولیکئ.|برای محاسبۀ مجموع، مقدار و اندازۀ معتبر بسته را وارد کنید.
Available: {0}|موجود مقدار: {0}|مقدار موجود: {0}
Available: {0} · Cost: {1}|موجود مقدار: {0} · لګښت: {1}|مقدار موجود: {0} · هزینه: {1}
{0} available|{0} موجود دي|{0} موجود است
{0} available · Destination capacity: {1}|{0} موجود دي · د مقصد ظرفیت: {1}|{0} موجود است · ظرفیت مقصد: {1}
Transfer Quantity|د لېږد مقدار|مقدار انتقال
Create Purchase Order|د پېرود فرمایش جوړ کړئ|ایجاد سفارش خرید
Confirm correction|سمون تایید کړئ|تأیید اصلاح
Update Stock|موجودي تازه کړئ|به‌روزرسانی موجودی
Available at source: {0}|په سرچینه کې موجودي: {0}|موجودی در مبدأ: {0}
Saved.|خوندي شو.|ذخیره شد.
Transfer saved. Select Complete transfer to move the stock.|لېږد خوندي شو. د موجودۍ د لېږدولو لپاره «لېږد بشپړ کړئ» وټاکئ.|انتقال ذخیره شد. برای انتقال موجودی «تکمیل انتقال» را انتخاب کنید.
Recorded loss: {0}|ثبت شوی تاوان: {0}|ضرر ثبت‌شده: {0}
{0} added to cart.|{0} ټوکرۍ ته زیات شول.|{0} به سبد خرید افزوده شد.
Add a location in Shops before creating a purchase order.|د پېرود فرمایش تر جوړولو مخکې په دوکانونو کې یو ځای زیات کړئ.|پیش از ایجاد سفارش خرید، در بخش فروشگاه‌ها یک مکان اضافه کنید.
Select an available product for each line.|د هرې کرښې لپاره موجود محصول وټاکئ.|برای هر ردیف یک محصول موجود انتخاب کنید.
No warehouse is available.|ګدام نشته.|هیچ انباری موجود نیست.
Not available|شته نه دي|موجود نیست
Active Quantity|فعال مقدار|مقدار فعال
Waiting Quantity|منتظر مقدار|مقدار در انتظار
Total Quantity|ټول مقدار|مقدار کل
Updated At|د تازه کېدو وخت|زمان به‌روزرسانی
Maximum Quantity|اعظمي مقدار|حداکثر مقدار
Payment Status|د تادیې حالت|وضعیت پرداخت
Partially paid|یوه برخه تادیه شوې|بخشی پرداخت شده
Unpaid|نه دی تادیه شوی|پرداخت نشده
Receive this order at the warehouse, then transfer stock to {0}.|دا فرمایش په ګدام کې ترلاسه کړئ، بیا توکي {0} ته ولېږدوئ.|این سفارش را در انبار دریافت کنید، سپس کالا را به {0} انتقال دهید.
Add supplier|عرضه کوونکی زیات کړئ|افزودن تأمین‌کننده
Edit supplier|عرضه کوونکی سم کړئ|ویرایش تأمین‌کننده
Add customer|پېرودونکی زیات کړئ|افزودن مشتری
Add shop|دوکان زیات کړئ|افزودن فروشگاه
Edit shop|دوکان سم کړئ|ویرایش فروشگاه
Set as warehouse|د ګدام په توګه وټاکئ|تعیین به‌عنوان انبار
Record expense|لګښت ثبت کړئ|ثبت مصرف
Record payment|تادیه ثبت کړئ|ثبت پرداخت
Update due date|ټاکلې نېټه تازه کړئ|به‌روزرسانی تاریخ سررسید
Account Type|د حساب ډول|نوع حساب
Stock record|د موجودۍ ریکارډ|رکورد موجودی
Damaged Quantity|د زیانمنو توکو مقدار|مقدار آسیب‌دیده
pcs|دانه|عدد
kg|کیلوګرام|کیلوگرام
L|لېټر|لیتر
Qty|مقدار|مقدار
Due|سررسېد|سررسید
No minimum|لږترلږه حد نشته|حداقل ندارد
Inventory alerts|د موجودۍ خبرتیاوې|هشدارهای موجودی
Choose under {0}|د {0} فرعي کټګوري وټاکئ|زیرمجموعۀ {0} را انتخاب کنید
Select {0}|{0} وټاکئ|{0} را انتخاب کنید
Enter a whole package count and a positive amount per package.|د بستو پوره شمېر او د هرې بستې لپاره مثبت مقدار ولیکئ.|تعداد صحیح بسته‌ها و مقدار مثبت هر بسته را وارد کنید.
Use up to three decimals for the amount per package.|د هرې بستې د مقدار لپاره تر درې اعشاري ځایونو پورې وکاروئ.|برای مقدار هر بسته حداکثر سه رقم اعشار استفاده کنید.
Products and stock by location|محصولات او موجودي د ځای له مخې|محصولات و موجودی بر اساس مکان
Warehouse Inventory. Scroll horizontally to view all columns.|د ګدام موجودي. د ټولو ستونونو لپاره افقي سکرول وکړئ.|موجودی انبار. برای دیدن تمام ستون‌ها افقی پیمایش کنید.
Select a shop|دوکان وټاکئ|فروشگاه را انتخاب کنید
Select a supplier|عرضه کوونکی وټاکئ|تأمین‌کننده را انتخاب کنید
Select a customer|پېرودونکی وټاکئ|مشتری را انتخاب کنید
More actions for {0}|د {0} نورې کړنې|عملیات بیشتر برای {0}
Sun|یونۍ|یکشنبه
Mon|دونۍ|دوشنبه
Tue|درېنۍ|سه‌شنبه
Wed|څلورنۍ|چهارشنبه
Thu|پنځنۍ|پنجشنبه
Fri|جمعه|جمعه
Sat|شنبه|شنبه
Jan|جنوري|جنوری
Feb|فبروري|فبروری
Mar|مارچ|مارچ
Apr|اپرېل|اپریل
May|مې|می
Jun|جون|جون
Jul|جولای|جولای
Aug|اګست|اگست
Sep|سپتمبر|سپتمبر
Oct|اکتوبر|اکتوبر
Nov|نومبر|نومبر
Dec|دسمبر|دسمبر
Stock Movements|د موجودۍ خوځښتونه|گردش موجودی
Received Purchases|ترلاسه شوي پېرودونه|خریدهای دریافت‌شده
Sales|پلور|فروش
Activity|فعالیت|فعالیت
Payments|تادیات|پرداخت‌ها
Movement|خوځښت|گردش
Action|کړنه|عملیات
Actor|ترسره کوونکی|انجام‌دهنده
Roles|دندې|نقش‌ها
Role|دنده|نقش
Confirm|تایید|تأیید
Update|تازه کول|به‌روزرسانی
New password|نوی پټنوم|رمز عبور جدید
Select a unit|واحد وټاکئ|واحد را انتخاب کنید
Reminder|یادونه|یادآوری
Low Stock Threshold|د کمې موجودۍ حد|حد کمبود موجودی
Maximum Capacity|اعظمي ظرفیت|حداکثر ظرفیت
Return Quantity|د بېرته سپارنې مقدار|مقدار برگشتی
Return Reason|د بېرته سپارنې دلیل|دلیل برگشت
Customer Return|د پېرودونکي بېرته سپارنه|برگشت مشتری
Supplier Return|عرضه کوونکي ته بېرته سپارنه|برگشت به تأمین‌کننده
Partial|نیمګړی|قسمی
Outstanding|پاتې پور|بدهی باقی‌مانده
Receivables|ترلاسه کېدونکي پورونه|مطالبات
Payables|ورکړل کېدونکي پورونه|بدهی‌ها
Max Quantity|اعظمي مقدار|حداکثر مقدار
Quantity available|موجود مقدار|مقدار موجود
Sold|پلورل شوی|فروخته‌شده
Waiting|په تمه|در انتظار
Batch|بسته|بسته
Expired Stock|وخت تېره موجودي|موجودی منقضی‌شده
Unknown|نامعلوم|نامعلوم
Source|سرچینه|مبدأ
Destination Capacity|د مقصد ظرفیت|ظرفیت مقصد
Remaining|پاتې|باقی‌مانده
Report Period|د راپور موده|دورۀ گزارش
Week|اونۍ|هفته
Date|نېټه|تاریخ
Search Customers|پېرودونکي ولټوئ|جستجوی مشتریان
Search Suppliers|عرضه کوونکي ولټوئ|جستجوی تأمین‌کنندگان
Search Employees|کارکوونکي ولټوئ|جستجوی کارمندان
No alerts found.|هیڅ خبرتیا ونه موندل شوه.|هیچ هشداری یافت نشد.
Please try again.|بیا هڅه وکړئ.|دوباره تلاش کنید.
Chart plot|د چارټ ساحه|محوطۀ نمودار
Dashboard content|د داشبورډ منځپانګه|محتوای داشبورد
Breadcrumb|د پاڼې مسیر|مسیر صفحه
`.trim().split("\n").map(line => {
            const [key, ps, fa] = line.split("|");
            return [key.toLowerCase(), { ps, "fa-AF": fa }];
        })
    ]);
    const storageKey = "inventory-language";
    const languages = ["en", "ps", "fa-AF"];
    let language = "en";
    try {
        const saved = localStorage.getItem(storageKey);
        if (languages.includes(saved)) language = saved;
    } catch { /* English remains available without storage. */ }

    const root = document.documentElement;
    const applyDirection = () => {
        root.lang = language;
        root.dir = language === "en" ? "ltr" : "rtl";
    };
    applyDirection();

    const normalize = value => value.trim().replace(/\s+/g, " ");
    const translate = source => {
        if (language === "en" || typeof source !== "string") return source;
        const key = normalize(source);
        const direct = dictionary.get(key.toLowerCase())?.[language];
        if (direct) return direct;
        const suffix = key.match(/^(.+?)\s+(\([^()]+\)|[#·]\s*\d+|\d+)$/);
        const base = suffix && dictionary.get(suffix[1].toLowerCase())?.[language];
        if (base) {
            const inner = suffix[2].slice(1, -1);
            const qualifier = suffix[2].startsWith("(")
                ? "(" + (dictionary.get(inner.toLowerCase())?.[language] ?? inner.replace(/^AFN\/(.+)$/, (_, unit) => "AFN/" + translate(unit))) + ")"
                : suffix[2];
            return base + " " + qualifier;
        }
        if (key.startsWith("Delete stock at ")) {
            return dictionary.get("delete stock record")?.[language] + " · " + key.slice(16);
        }
        if (key.startsWith("Welcome back, ")) {
            return dictionary.get("welcome back!")?.[language] + " " + key.slice(14);
        }
        if (key.startsWith("More actions for ")) {
            return dictionary.get("more actions")?.[language] + " · " + key.slice(17);
        }
        return source;
    };

    const knownUnits = new Set(["pcs", "kg", "L"]);
    const translateUnit = unit => knownUnits.has(unit) ? translate(unit) : unit;
    function displayArgument(value) {
        if (!value || typeof value !== "object") return String(value);
        if ("orderItem" in value) {
            // The orders API emits a display string with a plain decimal and the unit at the end.
            // Match only that suffix so names containing a multiplication sign are preserved.
            return String(value.orderItem).replace(/( [×x] [+-]?\d+(?:\.\d+)? )(pcs|kg|L)$/,
                (_, suffix, unit) => suffix + translateUnit(unit));
        }
        if ("quantity" in value) return String(value.quantity) + " " + translateUnit(value.unit);
        if ("ui" in value) return translate(value.ui);
        return String(value);
    }

    const format = (source, values = []) => translate(source).replace(/\{(\d+)\}/g,
        (token, index) => index in values ? displayArgument(values[index]) : token);
    const labels = new WeakMap();
    const attributes = new WeakMap();
    const translatedAttributes = ["placeholder", "aria-label", "title"];
    function updateText(text, source = text.data, values = []) {
        if (!source.trim()) return;
        const shown = format(source, values);
        const rendered = source.replace(source.trim(), () => shown.trim());
        labels.set(text, { source, values, rendered });
        if (text.data !== rendered) text.data = rendered;
    }

    function updateAttribute(element, name) {
        const value = element.getAttribute(name);
        if (!value) return;
        const fields = attributes.get(element) ?? new Map();
        const previous = fields.get(name);
        const source = previous?.shown === value ? previous.source : value;
        const shown = translate(source);
        fields.set(name, { source, shown });
        attributes.set(element, fields);
        if (shown !== value) element.setAttribute(name, shown);
    }

    function label(element, source, values = []) {
        element.textContent = source;
        if (element.firstChild) updateText(element.firstChild, source, values);
    }

    function localizeStatic(container) {
        const walker = document.createTreeWalker(container, NodeFilter.SHOW_TEXT, {
            acceptNode: text => text.parentElement.closest("script, style, svg, select")
                ? NodeFilter.FILTER_REJECT : NodeFilter.FILTER_ACCEPT
        });
        for (let text = walker.nextNode(); text; text = walker.nextNode()) updateText(text);
    }

    function rerender() {
        const walker = document.createTreeWalker(document.documentElement, NodeFilter.SHOW_TEXT);
        for (let text = walker.nextNode(); text; text = walker.nextNode()) {
            const bound = labels.get(text);
            if (bound && text.data === bound.rendered) updateText(text, bound.source, bound.values);
        }
        document.querySelectorAll("[placeholder], [aria-label], [title]").forEach(element =>
            translatedAttributes.forEach(name => updateAttribute(element, name)));
    }

    window.imsI18n = { translate, format, label, updateText };
    document.addEventListener("DOMContentLoaded", () => {
        localizeStatic(document.head.querySelector("title"));
        if (document.body.classList.contains("ims-dashboard")) {
            document.querySelectorAll(".topbar, #detail > .actions").forEach(localizeStatic);
        } else {
            localizeStatic(document.body);
        }
        rerender();

        const picker = document.createElement("select");
        picker.className = "language-picker";
        picker.dir = "auto";
        picker.setAttribute("aria-label", "Language");
        for (const [value, caption] of [["en", "English"], ["ps", "پښتو"], ["fa-AF", "دری"]]) {
            const option = new Option(caption, value);
            option.lang = value;
            picker.append(option);
        }
        picker.value = language;
        const actions = document.querySelector(".topbar .actions");
        if (actions) actions.insertBefore(picker, document.getElementById("theme-toggle"));
        else {
            picker.classList.add("public-language-picker");
            document.body.append(picker);
        }
        updateAttribute(picker, "aria-label");
        picker.addEventListener("change", () => {
            language = picker.value;
            try { localStorage.setItem(storageKey, language); } catch { /* Keep the choice for this page. */ }
            applyDirection();
            rerender();
            document.dispatchEvent(new Event("ims:languagechange"));
        });

        const observer = new MutationObserver(records => {
            for (const record of records) {
                if (record.type === "attributes") {
                    updateAttribute(record.target, record.attributeName);
                } else {
                    for (const item of record.addedNodes) {
                        if (item.nodeType !== Node.ELEMENT_NODE) continue;
                        translatedAttributes.forEach(name => updateAttribute(item, name));
                        item.querySelectorAll("[placeholder], [aria-label], [title]").forEach(element =>
                            translatedAttributes.forEach(name => updateAttribute(element, name)));
                    }
                }
            }
        });
        observer.observe(document.body, { subtree: true, childList: true, attributes: true, attributeFilter: translatedAttributes });
    });
})();
