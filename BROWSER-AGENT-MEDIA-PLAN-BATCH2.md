# Media generation plan for a browser agent (Google AI Studio) — batch 2

Goal: narration audio and one cover image for 24 stories of an Arabic reading app. You only generate and download files. Do not edit any code.

## Rules

- Use the Google AI Studio account already signed in. Never enter passwords, never create API keys, never enable Google Drive saving (choose "Cancel and use Temporary chat" if asked).
- Name every downloaded file EXACTLY as given in its step (rename after download if needed) and put all files in ONE folder on the Desktop named `studio_batch2`. Exact names matter: the app maps files to stories by name.
- Do the steps in order. If a step fails or a quota/limit/CAPTCHA appears, stop and report the step number. You may continue on a later day from the step where you stopped.
- Never change the Arabic text. Paste it exactly, with every diacritic and period.

## Part A — Audio

Open https://aistudio.google.com/generate-speech , click "Create new dialog" (model Gemini 3.8 Flash TTS).
One-time setup: speaker card on the right → choose voice **Lumi** (Tutor, "Warm and approachable"). Then "Style" → type and press Enter, then Escape:
`Calm, clear Arabic teacher reading Modern Standard Arabic aloud to a teenage learner. Pronounce every short vowel exactly as written. Moderate pace. Pause for a full second after each sentence.`

For each step: click the text box, Ctrl+A, paste the text, Ctrl+Enter, wait until the player shows a duration, pause it, click Download, then rename the file to the given name.

### A1. File name: `level1_workshop_story.wav`

```
دَخَلَ خَالِدٌ غُرْفَةَ الرَّسْمِ. أَحْضَرَ وَرَقًا أَبْيَضَ وَأَلْوَانًا. رَسَمَ بَحْرًا وَاسِعًا وَسَفِينَةً. عَلَّقَ اللَّوْحَةَ عَلَى الجِدَارِ. أُعْجِبَ الزُّمَلَاءُ بِالرَّسْمِ الجَمِيلِ.
```

### A2. File name: `level1_workshop_dict.wav`

```
رَسَمَتْ نُورَةُ لَوْحَةً مُلَوَّنَةً بِيَدِهَا. حَفِظَ التَّلَامِيذُ أَدَوَاتِ الرَّسْمِ بِنِظَامٍ. كَافَأَ المُعَلِّمُ الفَائِزِينَ بِجَائِزَةٍ قَيِّمَةٍ.
```

### A3. File name: `level1_breakfast_story.wav`

```
اسْتَيْقَظَتْ سَلْمَى مُبَكِّرَةً اليَوْمَ. دَخَلَتِ المَطْبَخَ مَعَ أَخِيهَا. جَهَّزَا خُبْزًا سَاخِنًا وَجُبْنًا. صَبَّتْ سَلْمَى عَصِيرَ البُرْتُقَالِ. اجْتَمَعَتِ الأُسْرَةُ حَوْلَ المَائِدَةِ.
```

### A4. File name: `level1_breakfast_dict.wav`

```
أَعَدَّتِ الأُمُّ فَطُورًا صِحِّيًّا لِأَبْنَائِهَا. شَرِبَ الصِّغَارُ الحَلِيبَ الدَّافِئَ صَبَاحًا. تَعَاوَنُوا عَلَى تَرْتِيبِ المَائِدَةِ بِهُدُوءٍ.
```

### A5. File name: `level1_planting_story.wav`

```
حَفَرَ مَازِنٌ حُفْرَةً صَغِيرَةً. وَضَعَ فِيهَا شَتْلَةَ لَيْمُونٍ. سَقَى التُّرْبَةَ مَاءً نَقِيًّا. نَمَتِ الأَوْرَاقُ الخَضْرَاءُ سَرِيعًا.
```

### A6. File name: `level1_planting_dict.wav`

```
زَرَعَ الفَلَّاحُ بُذُورَ القَمْحِ فِي الحَقْلِ. سَقَى رَامِي الشَّجَرَةَ مَاءً غَزِيرًا. ظَهَرَتْ زُهُورٌ بَيْضَاءُ تُشْبِهُ اللُّؤْلُؤَ.
```

### A7. File name: `level1_camping_story.wav`

```
خَرَجَ الأَصْدِقَاءُ فِي رِحْلَةٍ. نَصَبُوا خَيْمَةً قُرْبَ الجَبَلِ. جَمَعَ فَارِسٌ الحَطَبَ اليَابِسَ. شَرِبُوا شَايًا دَافِئًا مَسَاءً. نَظَّفُوا المَكَانَ قَبْلَ العَوْدَةِ.
```

### A8. File name: `level1_camping_dict.wav`

```
أَضَاءَ الكَشَّافَةُ مِصْبَاحًا قَوِيًّا فِي الظَّلَامِ. اتَّبَعُوا الطَّرِيقَ الآمِنَ حَتَّى وَصَلُوا. حَمَلَ القَائِدُ حَقِيبَتَهُ وَمِيَاهَهُ بِنَشَاطٍ.
```

### A9. File name: `level2_telescope_story.wav`

```
وَضَعَ زِيَادٌ مِنْظَارًا صَغِيرًا فَوْقَ سَطْحِ المَنْزِلِ. انْتَظَرَ مَعَ أُخْتِهِ هُدُوءَ اللَّيْلِ الصَّافِي. وَجَّهَ العَدَسَةَ بِدِقَّةٍ نَحْوَ القَمَرِ المُنِيرِ. رَأَتْ أُخْتُهُ الفُوَّهَاتِ الدَّائِرِيَّةَ بِوُضُوحٍ شَدِيدٍ. سَجَّلَ الشَّقِيقَانِ أَسْمَاءَ النُّجُومِ اللَّامِعَةِ فِي دَفْتَرٍ.
```

### A10. File name: `level2_telescope_dict.wav`

```
تَأَمَّلَ الرَّاصِدُ النُّجُومَ المُضِيئَةَ فِي السَّمَاءِ. طَرَحَ الطُّلَّابُ سُؤَالًا ذَكِيًّا عَنْ حَرَكَةِ الكَوَاكِبِ. سَجَّلُوا مُلَاحَظَاتِهِمْ بِدِقَّةٍ حَتَّى طُلُوعِ الفَجْرِ.
```

### A11. File name: `level2_carpenter_story.wav`

```
يَزُورُ حَسَنٌ وَرْشَةَ خَالِهِ النَّجَّارِ كُلَّ خَمِيسٍ. يَقِيسُ الخَشَبَ بِالمِسْطَرَةِ الطَّوِيلَةِ قَبْلَ قَطْعِهِ. صَنَعَ هَذَا الأُسْبُوعَ رَفًّا مُتْقَنًا لِحُجْرَتِهِ. طَلَاهُ بِدِهَانٍ بُنِّيٍّ هَادِئٍ يَحْمِي السَّطْحَ. شَعَرَ بِفَخْرٍ كَبِيرٍ حِينَ رَتَّبَ كُتُبَهُ عَلَيْهِ.
```

### A12. File name: `level2_carpenter_dict.wav`

```
صَنَعَتْ مَرْيَمُ صُنْدُوقًا خَشَبِيًّا لِحِفْظِ أَدَوَاتِهَا. يَرْتَدِي النَّجَّارُ نَظَّارَةً وَاقِيَةً أَثْنَاءَ العَمَلِ. نَظَّفَ العُمَّالُ وَرْشَتَهُمْ وَأَغْلَقُوا نَوَافِذَهَا مَسَاءً.
```

### A13. File name: `level2_friendship_story.wav`

```
غَابَ فُؤَادٌ عَنِ الصَّفِّ الثَّامِنِ بِسَبَبِ الزُّكَامِ. كَتَبَ صَدِيقُهُ كَرِيمٌ مُلَخَّصًا وَاضِحًا لِلدُّرُوسِ الجَدِيدَةِ. زَارَهُ مَسَاءً وَسَلَّمَهُ الأَوْرَاقَ المُرَتَّبَةَ بِابْتِسَامَةٍ. شَرَحَ لَهُ المَسَائِلَ الرِّيَاضِيَّةَ بِهُدُوءٍ وَصَبْرٍ. شَكَرَ فُؤَادٌ زَمِيلَهُ الوَفِيَّ عَلَى مُبَادَرَتِهِ الطَّيِّبَةِ.
```

### A14. File name: `level2_friendship_dict.wav`

```
زَارَ الأَصْدِقَاءُ زَمِيلَهُمْ وَاطْمَأَنُّوا عَلَى صِحَّتِهِ. قَرَأَ فُؤَادٌ الرِّسَالَةَ اللَّطِيفَةَ بِسَعَادَةٍ بَالِغَةٍ. الصَّدِيقُ المُخْلِصُ يُسَانِدُ صَاحِبَهُ فِي الضِّيقِ وَالرَّخَاءِ.
```

### A15. File name: `level2_swimming_story.wav`

```
يَتَدَرَّبُ بَاسِمٌ فِي المَسْبَحِ الرِّيَاضِيِّ ثَلَاثَ مَرَّاتٍ أُسْبُوعِيًّا. يَسْتَمِعُ دَائِمًا إِلَى إِرْشَادَاتِ المُدَرِّبِ بِانْتِبَاهٍ. تَعَلَّمَ تَنْظِيمَ النَّفَسِ أَثْنَاءَ الانْدِفَاعِ تَحْتَ المَاءِ. قَطَعَ مَسَافَةَ السِّبَاقِ فِي زَمَنٍ قِيَاسِيٍّ جَدِيدٍ. هَنَّأَهُ زُمَلَاؤُهُ عَلَى هَذَا التَّقَدُّمِ الرَّائِعِ.
```

### A16. File name: `level2_swimming_dict.wav`

```
وَصَلَ السَّبَّاحُونَ إِلَى نِهَايَةِ المَسْبَحِ مُسْرِعِينَ. حَافَظُوا عَلَى هُدُوئِهِمْ وَتَنَفَّسُوا بِانْتِظَامٍ. جَرَى اللَّاعِبُ سَرِيعًا نَحْوَ خَطِّ البِدَايَةِ.
```

### A17. File name: `level3_newspaper_story.wav`

```
اجتمع فريق الصحافة المدرسية صباح الأحد للتخطيط للعدد الجديد. اختار يزن كتابة تحقيق قصير عن ترشيد استهلاك الكهرباء في الفصول. أجرت زميلته ندى مقابلة مع مشرف المختبر حول سلامة التجارب. راجع المعلم المسودات وقدّم ملاحظات مفيدة لتحسين العبارات. طُبعت المجلة يوم الخميس ووُزِّعت على طلاب المرحلة الإعدادية. فرح أعضاء الفريق حين قرأ زملاؤهم المقالات وناقشوها في الاستراحة.
```

### A18. File name: `level3_newspaper_dict.wav`

```
أعدت هيئة التحرير مقالا واضحا عن نظافة البيئة. تعاون الطلاب وجمعوا معلومات دقيقة من المصادر الموثوقة. نشر المحرر التقرير في الصفحة الأولى من المجلة.
```

### A19. File name: `level3_weather_station_story.wav`

```
ركّب طلال محطة رصد صغيرة في شرفة بيته لمتابعة حالة الجو. تقيس المحطة درجة الحرارة وسرعة الرياح ونسبة الرطوبة كل ساعة. ينقل الحساس البيانات تلقائيا إلى شاشة رقمية داخل الغرفة. لاحظ طلال هبوطا سريعا في الضغط الجوي قبل هطول المطر بساعات. أخبر أسرته بالتوقعات فحملوا مظلاتهم قبل الخروج إلى أعمالهم.
```

### A20. File name: `level3_weather_station_dict.wav`

```
يؤدي تغير الضغط الجوي إلى هبوب رياح سريعة. سجلت الأجهزة قراءة جديدة لنسبة الرطوبة مساء. حمل الموظفون مظلاتهم حين رأوا الغيوم الكثيفة.
```

### A21. File name: `level3_archery_story.wav`

```
انضم عادل إلى نادي القوس والسهم في بداية العطلة الصيفية. في الأسبوع الأول أخطأت سهامه الدائرة الوسطى بسبب التسرع. علّمه المدرب كيف يثبّت قدميه ويتنفس ببطء قبل إفلات الوتر. واظب عادل على التمرين الهادئ حتى تحسنت دقته يوما بعد يوم. وفي بطولة الناشئين أصاب الهدف وحصل على المركز الثاني بجدارة.
```

### A22. File name: `level3_archery_dict.wav`

```
وقف الرامي بهدوء ووجه سهمه نحو الدائرة الصفراء. يحتاج التصويب المتقن إلى تركيز شديد وصبر طويل. احتفل اللاعبون بالفوز وشكروا الجمهور على مؤازرته.
```

### A23. File name: `level3_bakery_story.wav`

```
رافق منير والده فجرا إلى المخبز القريب من حارتهم. شاهد العمال يعجنون الدقيق والماء والخميرة في أوعية معدنية كبيرة. تُترك العجينة في مكان دافئ ساعة كاملة حتى تختمر وترتفع. بعد ذلك يشكّل الخباز الأقراص بمهارة ويُدخلها إلى الفرن الساخن. تنتشر رائحة الخبز الشهية في الشارع مع طلوع الصباح. عاد منير إلى البيت يحمل أرغفة ساخنة وهو يقدّر جهد الخبازين.
```

### A24. File name: `level3_bakery_dict.wav`

```
يبدأ الخباز عمله مبكرا ليجهز الغذاء الطازج للناس. اشترت العائلة خبزا ساخنا وفطائر شهية من الفرن. حافظوا على نظافة المطبخ ورتبوا الأواني فوق الرفوف.
```

### A25. File name: `level4_coral_reefs_story.wav`

```
تُعد الشعاب المرجانية من أغنى البيئات البحرية بالكائنات الحية الملوّنة. تعيش داخل أنسجة المرجان طحالب دقيقة تمده بالغذاء وتمنحه ألوانه الزاهية. غير أن ارتفاع حرارة مياه البحر يدفع المرجان إلى طرد هذه الطحالب النافعة. ونتيجة لذلك يفقد المرجان لونه الطبيعي ويتحول إلى اللون الأبيض الشاحب. إذا استمر هذا الإجهاد الحراري طويلا يضعف المرجان وتتراجع الأسماك التي تحتمي به. لذلك يتعاون العلماء لحماية السواحل وتقليل التلوث كي تستعيد الشعاب عافيتها.
```

### A26. File name: `level4_coral_reefs_dict.wav`

```
تحمي الشعاب المرجانية السواحل من الأمواج القوية. يؤثر التلوث سلبا في البيئة البحرية وكائناتها الدقيقة. تعاون العلماء وأطلقوا مبادرات نافعة لصون المحيطات.
```

### A27. File name: `level4_sleep_focus_story.wav`

```
يظن بعض الطلاب أن السهر الطويل ليلة الامتحان يمنحهم وقتا إضافيا للمراجعة. لكن الدماغ يحتاج إلى ساعات نوم كافية ليرتّب المعلومات الجديدة ويثبّتها في الذاكرة. عندما يقل النوم يتشتت الانتباه في الصباح ويصعب استرجاع القوانين والأفكار. كما أن الضوء الساطع المنبعث من الشاشات ليلا يؤخر الشعور بالنعاس الطبيعي. ولهذا السبب يحرص المتفوقون على تقسيم المذاكرة خلال الأسبوع والنوم مبكرا. فالذهن المستريح يقرأ الأسئلة بوضوح ويكتشف الحلول بدقة وثقة.
```

### A28. File name: `level4_sleep_focus_dict.wav`

```
يمنح النوم المبكر الدماغ قدرة عالية على التركيز. أغلق الطلاب أجهزتهم الذكية بهدوء قبل موعد النوم. استيقظ الفتى نشيطا فأجاب عن الأسئلة باطمئنان.
```

### A29. File name: `level4_solar_car_story.wav`

```
شارك فريق النادي العلمي في مسابقة لتصميم مجسّم سيارة صغيرة تعمل بالطاقة الشمسية. في التجربة الأولى تحركت السيارة ببطء شديد وتوقفت قبل نهاية المضمار. فحص أعضاء الفريق التصميم فاكتشفوا أن الهيكل المعدني ثقيل وأن اللوح الشمسي في الظل. استبدلوا القطع الثقيلة بخشب خفيف متين وعدّلوا زاوية اللوح ليواجه أشعة الشمس مباشرة. وبفضل تخفيف الوزن وزيادة الكهرباء المتولّدة انطلقت السيارة بسرعة مضاعفة. اجتازت السيارة خط النهاية في المركز الأول وسط تصفيق الحاضرين. أدرك الفريق يومها أن تحليل سبب المشكلة بهدوء هو أقصر طريق إلى الابتكار.
```

### A30. File name: `level4_solar_car_dict.wav`

```
تتحول أشعة الشمس الساطعة إلى كهرباء نظيفة. فحص المهندسون الأجزاء بدقة وعدلوا زاوية اللوح. حقق المبتكرون فوزا باهرا بفضل تفاؤلهم وصبرهم.
```

### A31. File name: `level4_team_rowing_story.wav`

```
تدرّب ستة أصدقاء على سباق التجديف في بحيرة هادئة تحيط بها الأشجار. كان كل شاب منهم يتمتع بقوة بدنية عالية، لكن القارب ظل ينحرف ويتأخر. يرجع سبب ذلك إلى أن كل مجدّف كان يضرب الماء بسرعته الخاصة دون تنسيق. وحين تتعارض حركة المجاديف تضطرب المياه حول القارب وتضيع القوة المبذولة. اتفق الفريق على اتباع نداء القائد في المقدمة ليسحبوا المجاديف في لحظة واحدة. ومع توحيد الإيقاع انساب القارب فوق صفحة الماء كالسهم وحقق أفضل توقيت له.
```

### A32. File name: `level4_team_rowing_dict.wav`

```
تنساب القوارب بسلاسة حين يتحد إيقاع الفريق. أصغى الرياضيون إلى توجيهات قائدهم منذ البداية. حافظوا على توازن القارب ولم يتأخروا عن الموعد.
```

### A33. File name: `level4_mountain_compass_story.wav`

```
صعدت مجموعة الجوالة مع قائدها مسارا جبليا مرسوما للوصول إلى نقطة المراقبة. وفي منتصف الطريق هبط ضباب كثيف حجب القمم البعيدة والعلامات الحجرية. في الوقت نفسه نفدت بطارية الهاتف سريعا لأن البرودة الشديدة تُضعف كفاءة البطاريات. أخرج القائد خريطة ورقية وبوصلة مغناطيسية لا تعتمد على الكهرباء أو الأبراج. حدّد الشباب اتجاه الشمال بدقة ثم طابقوا انحناءات الوادي على الخريطة. وبفضل هذه المهارة التقليدية واصلوا السير بأمان حتى بلغوا المخيم قبل المساء.
```

### A34. File name: `level4_mountain_compass_dict.wav`

```
تساعد الخريطة الواضحة المسافرين في الظروف الصعبة. اتجه الكشافة شمالا مسترشدين بإبرة البوصلة المغناطيسية. يواجه المغامرون الطقس البارد باستعداد ويؤمنون بقدرتهم.
```

### A35. File name: `level4_clay_jar_story.wav`

```
في عطلة الصيف زارت ريم بيت جدتها في القرية وسط البساتين الخضراء. قدّمت لها جدتها كوبا من الماء البارد صبّته من جرة فخارية موضوعة في الظل. تعجبت ريم من برودة الماء المنعشة رغم أن الجرة غير متصلة بالكهرباء. أوضحت لها جدتها أن الفخار يحتوي على مسام بالغة الدقة تسمح بتسرّب قطرات ضئيلة إلى السطح. وعندما يتبخر هذا الماء الخارجي في الهواء يسحب جزءا من الحرارة فيبرد الماء في الداخل. ابتسمت ريم حين ربطت بين حكمة الأجداد ودرس التبخر الذي تعلّمته في العلوم.
```

### A36. File name: `level4_clay_jar_dict.wav`

```
تمتص قطرات الماء الحرارة حين تتبخر في الهواء. صنع الحرفيون أواني فخارية تحفظ برودة الشراب. أثنى الضيوف على مهارة الصانع وإتقانه لعمله.
```

### A37. File name: `level5_ibn_al_haytham_story.wav`

```
نشأ العالم الحسن بن الهيثم في مدينة البصرة في القرن العاشر الميلادي واشتهر ببحوثه في الضوء. كان الاعتقاد السائد قديما أن العين ترسل أشعة غير مرئية نحو الأشياء فتبصرها. شكك ابن الهيثم في هذا الرأي واعتمد على التجربة العملية والملاحظة الدقيقة لاختباره. أثبت بتجاربه أن الإبصار يحدث عندما ينعكس الضوء عن الأجسام ويدخل إلى العين. ودرس انتقال الضوء في خطوط مستقيمة عبر ثقب صغير داخل حجرة مظلمة. لاحظ أن المشهد الخارجي يظهر مقلوبا على الجدار المقابل للثقب، وهي الفكرة التي مهدت لظهور الكاميرا لاحقا. جمع ابن الهيثم خلاصة أبحاثه في كتابه الشهير «المناظر» الذي ظل مرجعا علميا لقرون طويلة.
```

### A38. File name: `level5_ibn_al_haytham_dict.wav`

```
أجرى العلماء تجارب دقيقة لاكتشاف قوانين الضوء. ينتقل الشعاع الضوئي في خطوط مستقيمة عبر الفراغ. ترك الباحثون إرثا علميا عظيما أفاد الإنسانية.
```

### A39. File name: `level5_hydration_body_story.wav`

```
يشكل الماء أكثر من نصف وزن جسم الإنسان ويدخل في عمل جميع الخلايا والأنسجة. يعتمد الدم على الماء لنقل الأكسجين والعناصر الغذائية إلى مختلف أعضاء الجسم. كما يحافظ الماء على اعتدال حرارة الجسم عن طريق التعرق أثناء المجهود البدني أو الحر. وعندما يفقد الجسم سوائله دون تعويض يظهر الإرهاق والصداع ويقل التركيز الذهني. ليس الشعور بالعطش دائما أول علامة على حاجة الجسم إلى الماء، بل قد يتأخر أحيانا. لذلك ينصح الأطباء بشرب الماء بانتظام طوال اليوم ولا سيما عند ممارسة الرياضة.
```

### A40. File name: `level5_hydration_body_dict.wav`

```
يحتاج الرياضي إلى شرب الماء بانتظام لتعويض السوائل. يؤدي الجفاف الشديد إلى صداع وإرهاق وضعف في التركيز. حرص الأطباء على توعية الناس بأهمية الغذاء المتوازن.
```

### A41. File name: `level5_submarine_cables_story.wav`

```
يظن كثير من الناس أن اتصالات الإنترنت العالمية تنتقل أساسا عبر الأقمار الصناعية في الفضاء. والحقيقة أن أكثر من خمسة وتسعين في المئة من البيانات العابرة للقارات تمر عبر كابلات بحرية في قاع المحيطات. تحتوي هذه الكابلات على ألياف بصرية مصنوعة من خيوط زجاجية نقية لا يتجاوز سمك الواحد منها سمك الشعرة. تنقل هذه الخيوط الرسائل والصور ومقاطع الفيديو على هيئة نبضات ضوئية فائقة السرعة. يحيط المهندسون هذه الألياف بطبقات متينة من الفولاذ والبلاستيك لحمايتها من ضغط الأعماق ومراسي السفن. وتتولى سفن متخصصة مد هذه الخطوط ببطء ودقة عبر آلاف الكيلومترات بين السواحل. وبفضل هذه الشبكة الخفية تصل المعلومات بين أطراف العالم في أجزاء قليلة من الثانية.
```

### A42. File name: `level5_submarine_cables_dict.wav`

```
تمتد الشبكات البحرية آلاف الأميال تحت مياه المحيط. صمم المهندسون أغلفة فولاذية تقاوم الضغط العالي. مدوا الخطوط الزجاجية بدقة وربطوا القارات بعضها ببعض.
```

### A43. File name: `level5_arabic_calligraphy_story.wav`

```
يتميز الحرف العربي باتصال أشكاله ومرونة امتداده، مما أتاح للخطاطين ابتكار أساليب فنية متنوعة عبر القرون. يمثل الخط الكوفي أحد أقدم الخطوط العربية، ويمتاز بزواياه القائمة وتناسقه الهندسي الواضح في العمارة. أما خط النسخ فاشتهر بوضوح حروفه وتوازن مسافاته، فصار الخط المفضل لنسخ الكتب وتدوين العلوم. وللكتابة اليومية السريعة انتشر خط الرقعة لأن حروفه قصيرة ومختصرة ولا تحتاج إلى زخرفة. اعتمد الخطاطون قديما على أقلام القصب المجفف، وكانوا يقصون رأس القلم بزاوية محددة تناسب نوع الخط. كما ابتكروا نظام النقاط لضبط نسبة طول كل حرف وعرضه بدقة متناهية. وفي العصر الحديث انتقل هذا التراث إلى التصميم الرقمي ليظهر الحرف العربي واضحا على الشاشات.
```

### A44. File name: `level5_arabic_calligraphy_dict.wav`

```
تظهر الحروف العربية في اللوحات متناسقة وواضحة. اختار الخطاط قلما مناسبا وخط به عبارة بليغة. يبدع الفنانون حين يجمعون بين الأصالة والرؤية الحديثة.
```

### A45. File name: `level5_migratory_birds_story.wav`

```
تقطع ملايين الطيور المهاجرة كل عام آلاف الكيلومترات بحثا عن الدفء والغذاء الوفير. لا تضل هذه الطيور طريقها لأنها تجمع بين عدة وسائل طبيعية لتحديد الاتجاه. فهي تسترشد بموقع الشمس نهارا وبمواقع النجوم ليلا، كما تستشعر المجال المغناطيسي للأرض. وتستفيد الطيور الكبيرة مثل اللقلق من تيارات الهواء الدافئ الصاعدة لتحلق طويلا بأقل مجهود عضلي. وتطير بعض الأسراب في تشكيل منتظم يقلل مقاومة الهواء عن الطيور التي تتبع القائد. وتمثل البحيرات والواحات على طول المسار محطات راحة ضرورية تتزود فيها الطيور بالطاقة قبل إكمال الرحلة.
```

### A46. File name: `level5_migratory_birds_dict.wav`

```
تهتدي الطيور المهاجرة بالنجوم ومجال الأرض المغناطيسي. تستريح الأسراب فوق شواطئ هادئة قبل مواصلة الطيران. راقب العلماء مسار الهجرة وسجلوا نتائج مذهلة.
```

### A47. File name: `level5_aflaj_water_story.wav`

```
ابتكر سكان شبه الجزيرة العربية منذ قرون نظام الأفلاج لنقل المياه في المناطق الجافة دون مضخات. يبدأ الفلج من البئر الأم التي يحفرها الأهالي عند سفح الجبل للوصول إلى مخزون المياه الجوفية النقية. يمتد الماء بعد ذلك داخل نفق تحت الأرض بانحدار خفيف محسوب بدقة ليجري بفعل الجاذبية وحدها. يحمي هذا النفق الجوفي المياه من حرارة الشمس المرتفعة فيقل التبخر خلال رحلتها الطويلة. وعندما يصل الفلج إلى القرية يجعل الأهالي أول المجرى لمياه الشرب ثم تتفرع القنوات لري المزارع والبساتين. اعتمد الأهالي قديما على حركة الظل نهارا ومواقع النجوم ليلا لتقسيم حصص الري بعدل بين المزارعين. وما زال كثير من هذه الأفلاج يتدفق حتى اليوم شاهدا على براعة الهندسة المائية العربية.
```

### A48. File name: `level5_aflaj_water_dict.wav`

```
ابتكر الأجداد أنظمة ري ذكية تناسب الطبيعة الصحراوية. يجري الماء العذب في قنوات محفورة بمهارة فائقة. تعاونوا على صيانة الفلج وحفظوا ثروة القرية المائية.
```

## Part B — Cover images

Open https://aistudio.google.com/prompts/new_chat?model=gemini-nano-banana-2.1 . Right panel: Output format = "Images only". Remove "Grounding with Google Search" if present. Start a new chat every 8 images.

For each step: paste the prompt, Ctrl+Enter, wait for the image (1-2 min), download it, rename to the given name (keep the original extension, e.g. .jpg or .png).

### B1. File name: `level1_workshop_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "فِي غُرْفَةِ الرَّسْمِ — دَخَلَ خَالِدٌ غُرْفَةَ الرَّسْمِ. أَحْضَرَ وَرَقًا أَبْيَضَ وَأَلْوَانًا. رَسَمَ بَحْرًا وَاسِعًا وَسَفِينَةً. عَلَّقَ اللَّوْحَةَ عَلَى الجِدَارِ. أُعْجِبَ الزُّمَلَاءُ بِالرَّسْمِ الجَمِيلِ.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B2. File name: `level1_breakfast_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "فَطُورُ الصَّبَاحِ — اسْتَيْقَظَتْ سَلْمَى مُبَكِّرَةً اليَوْمَ. دَخَلَتِ المَطْبَخَ مَعَ أَخِيهَا. جَهَّزَا خُبْزًا سَاخِنًا وَجُبْنًا. صَبَّتْ سَلْمَى عَصِيرَ البُرْتُقَالِ. اجْتَمَعَتِ الأُسْرَةُ حَوْلَ المَائِدَةِ.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B3. File name: `level1_planting_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "شَجَرَةُ الحَدِيقَةِ — حَفَرَ مَازِنٌ حُفْرَةً صَغِيرَةً. وَضَعَ فِيهَا شَتْلَةَ لَيْمُونٍ. سَقَى التُّرْبَةَ مَاءً نَقِيًّا. نَمَتِ الأَوْرَاقُ الخَضْرَاءُ سَرِيعًا.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B4. File name: `level1_camping_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "خَيْمَةُ الكَشَّافَةِ — خَرَجَ الأَصْدِقَاءُ فِي رِحْلَةٍ. نَصَبُوا خَيْمَةً قُرْبَ الجَبَلِ. جَمَعَ فَارِسٌ الحَطَبَ اليَابِسَ. شَرِبُوا شَايًا دَافِئًا مَسَاءً. نَظَّفُوا المَكَانَ قَبْلَ العَوْدَةِ.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B5. File name: `level2_telescope_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "مِنْظَارُ السَّمَاءِ — وَضَعَ زِيَادٌ مِنْظَارًا صَغِيرًا فَوْقَ سَطْحِ المَنْزِلِ. انْتَظَرَ مَعَ أُخْتِهِ هُدُوءَ اللَّيْلِ الصَّافِي. وَجَّهَ العَدَسَةَ بِدِقَّةٍ نَحْوَ القَمَرِ المُنِيرِ. رَأَتْ أُخْتُهُ الفُوَّهَاتِ الدَّائِرِيَّةَ بِوُضُوحٍ شَدِيدٍ. سَجَّلَ الشَّقِيقَانِ أَسْمَاءَ النُّجُومِ اللَّامِعَةِ فِي دَفْتَرٍ.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B6. File name: `level2_carpenter_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "فِي وَرْشَةِ النِّجَارَةِ — يَزُورُ حَسَنٌ وَرْشَةَ خَالِهِ النَّجَّارِ كُلَّ خَمِيسٍ. يَقِيسُ الخَشَبَ بِالمِسْطَرَةِ الطَّوِيلَةِ قَبْلَ قَطْعِهِ. صَنَعَ هَذَا الأُسْبُوعَ رَفًّا مُتْقَنًا لِحُجْرَتِهِ. طَلَاهُ بِدِهَانٍ بُنِّيٍّ هَادِئٍ يَحْمِي السَّطْحَ. شَعَرَ بِفَخْرٍ كَبِيرٍ حِينَ رَتَّبَ كُتُبَهُ عَلَيْهِ.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B7. File name: `level2_friendship_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "دَفْتَرُ الزَّمِيلِ — غَابَ فُؤَادٌ عَنِ الصَّفِّ الثَّامِنِ بِسَبَبِ الزُّكَامِ. كَتَبَ صَدِيقُهُ كَرِيمٌ مُلَخَّصًا وَاضِحًا لِلدُّرُوسِ الجَدِيدَةِ. زَارَهُ مَسَاءً وَسَلَّمَهُ الأَوْرَاقَ المُرَتَّبَةَ بِابْتِسَامَةٍ. شَرَحَ لَهُ المَسَائِلَ الرِّيَاضِيَّةَ بِهُدُوءٍ وَصَبْرٍ. شَكَرَ فُؤَادٌ زَمِيلَهُ الوَفِيَّ عَلَى مُبَادَرَتِهِ الطَّيِّبَةِ.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B8. File name: `level2_swimming_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "تَدْرِيبُ السِّبَاحَةِ — يَتَدَرَّبُ بَاسِمٌ فِي المَسْبَحِ الرِّيَاضِيِّ ثَلَاثَ مَرَّاتٍ أُسْبُوعِيًّا. يَسْتَمِعُ دَائِمًا إِلَى إِرْشَادَاتِ المُدَرِّبِ بِانْتِبَاهٍ. تَعَلَّمَ تَنْظِيمَ النَّفَسِ أَثْنَاءَ الانْدِفَاعِ تَحْتَ المَاءِ. قَطَعَ مَسَافَةَ السِّبَاقِ فِي زَمَنٍ قِيَاسِيٍّ جَدِيدٍ. هَنَّأَهُ زُمَلَاؤُهُ عَلَى هَذَا التَّقَدُّمِ الرَّائِعِ.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B9. File name: `level3_newspaper_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "مجلة المدرسة — اجتمع فريق الصحافة المدرسية صباح الأحد للتخطيط للعدد الجديد. اختار يزن كتابة تحقيق قصير عن ترشيد استهلاك الكهرباء في الفصول. أجرت زميلته ندى مقابلة مع مشرف المختبر حول سلامة التجارب. راجع المعلم المسودات وقدّم ملاحظات مفيدة لتحسين العبارات. طُبعت المجلة يوم الخميس ووُزِّعت على طلاب المرحلة الإعدادية. فرح أعضاء الفريق حين قرأ زملاؤهم المقالات وناقشوها في الاستراحة.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B10. File name: `level3_weather_station_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "محطة الطقس الصغيرة — ركّب طلال محطة رصد صغيرة في شرفة بيته لمتابعة حالة الجو. تقيس المحطة درجة الحرارة وسرعة الرياح ونسبة الرطوبة كل ساعة. ينقل الحساس البيانات تلقائيا إلى شاشة رقمية داخل الغرفة. لاحظ طلال هبوطا سريعا في الضغط الجوي قبل هطول المطر بساعات. أخبر أسرته بالتوقعات فحملوا مظلاتهم قبل الخروج إلى أعمالهم.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B11. File name: `level3_archery_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "دقة التصويب — انضم عادل إلى نادي القوس والسهم في بداية العطلة الصيفية. في الأسبوع الأول أخطأت سهامه الدائرة الوسطى بسبب التسرع. علّمه المدرب كيف يثبّت قدميه ويتنفس ببطء قبل إفلات الوتر. واظب عادل على التمرين الهادئ حتى تحسنت دقته يوما بعد يوم. وفي بطولة الناشئين أصاب الهدف وحصل على المركز الثاني بجدارة.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B12. File name: `level3_bakery_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "رائحة الخبز الطازج — رافق منير والده فجرا إلى المخبز القريب من حارتهم. شاهد العمال يعجنون الدقيق والماء والخميرة في أوعية معدنية كبيرة. تُترك العجينة في مكان دافئ ساعة كاملة حتى تختمر وترتفع. بعد ذلك يشكّل الخباز الأقراص بمهارة ويُدخلها إلى الفرن الساخن. تنتشر رائحة الخبز الشهية في الشارع مع طلوع الصباح. عاد منير إلى البيت يحمل أرغفة ساخنة وهو يقدّر جهد الخبازين.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B13. File name: `level4_coral_reefs_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "حدائق تحت الأمواج — تُعد الشعاب المرجانية من أغنى البيئات البحرية بالكائنات الحية الملوّنة. تعيش داخل أنسجة المرجان طحالب دقيقة تمده بالغذاء وتمنحه ألوانه الزاهية. غير أن ارتفاع حرارة مياه البحر يدفع المرجان إلى طرد هذه الطحالب النافعة. ونتيجة لذلك يفقد المرجان لونه الطبيعي ويتحول إلى اللون الأبيض الشاحب. إذا استمر هذا الإجهاد الحراري طويلا يضعف المرجان وتتراجع الأسماك التي تحتمي به. لذلك يتعاون العلماء لحماية السواحل وتقليل التلوث كي تستعيد الشعاب عافيتها.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B14. File name: `level4_sleep_focus_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "سر الذاكرة القوية — يظن بعض الطلاب أن السهر الطويل ليلة الامتحان يمنحهم وقتا إضافيا للمراجعة. لكن الدماغ يحتاج إلى ساعات نوم كافية ليرتّب المعلومات الجديدة ويثبّتها في الذاكرة. عندما يقل النوم يتشتت الانتباه في الصباح ويصعب استرجاع القوانين والأفكار. كما أن الضوء الساطع المنبعث من الشاشات ليلا يؤخر الشعور بالنعاس الطبيعي. ولهذا السبب يحرص المتفوقون على تقسيم المذاكرة خلال الأسبوع والنوم مبكرا. فالذهن المستريح يقرأ الأسئلة بوضوح ويكتشف الحلول بدقة وثقة.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B15. File name: `level4_solar_car_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "سيارة تعمل بالشمس — شارك فريق النادي العلمي في مسابقة لتصميم مجسّم سيارة صغيرة تعمل بالطاقة الشمسية. في التجربة الأولى تحركت السيارة ببطء شديد وتوقفت قبل نهاية المضمار. فحص أعضاء الفريق التصميم فاكتشفوا أن الهيكل المعدني ثقيل وأن اللوح الشمسي في الظل. استبدلوا القطع الثقيلة بخشب خفيف متين وعدّلوا زاوية اللوح ليواجه أشعة الشمس مباشرة. وبفضل تخفيف الوزن وزيادة الكهرباء المتولّدة انطلقت السيارة بسرعة مضاعفة. اجتازت السيارة خط النهاية في المركز الأول وسط تصفيق الحاضرين. أدرك الفريق يومها أن تحليل سبب المشكلة بهدوء هو أقصر طريق إلى الابتكار.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B16. File name: `level4_team_rowing_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "قارب واحد وإيقاع واحد — تدرّب ستة أصدقاء على سباق التجديف في بحيرة هادئة تحيط بها الأشجار. كان كل شاب منهم يتمتع بقوة بدنية عالية، لكن القارب ظل ينحرف ويتأخر. يرجع سبب ذلك إلى أن كل مجدّف كان يضرب الماء بسرعته الخاصة دون تنسيق. وحين تتعارض حركة المجاديف تضطرب المياه حول القارب وتضيع القوة المبذولة. اتفق الفريق على اتباع نداء القائد في المقدمة ليسحبوا المجاديف في لحظة واحدة. ومع توحيد الإيقاع انساب القارب فوق صفحة الماء كالسهم وحقق أفضل توقيت له.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B17. File name: `level4_mountain_compass_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "البوصلة وسط الضباب — صعدت مجموعة الجوالة مع قائدها مسارا جبليا مرسوما للوصول إلى نقطة المراقبة. وفي منتصف الطريق هبط ضباب كثيف حجب القمم البعيدة والعلامات الحجرية. في الوقت نفسه نفدت بطارية الهاتف سريعا لأن البرودة الشديدة تُضعف كفاءة البطاريات. أخرج القائد خريطة ورقية وبوصلة مغناطيسية لا تعتمد على الكهرباء أو الأبراج. حدّد الشباب اتجاه الشمال بدقة ثم طابقوا انحناءات الوادي على الخريطة. وبفضل هذه المهارة التقليدية واصلوا السير بأمان حتى بلغوا المخيم قبل المساء.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B18. File name: `level4_clay_jar_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "سر الجرة الفخارية — في عطلة الصيف زارت ريم بيت جدتها في القرية وسط البساتين الخضراء. قدّمت لها جدتها كوبا من الماء البارد صبّته من جرة فخارية موضوعة في الظل. تعجبت ريم من برودة الماء المنعشة رغم أن الجرة غير متصلة بالكهرباء. أوضحت لها جدتها أن الفخار يحتوي على مسام بالغة الدقة تسمح بتسرّب قطرات ضئيلة إلى السطح. وعندما يتبخر هذا الماء الخارجي في الهواء يسحب جزءا من الحرارة فيبرد الماء في الداخل. ابتسمت ريم حين ربطت بين حكمة الأجداد ودرس التبخر الذي تعلّمته في العلوم.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B19. File name: `level5_ibn_al_haytham_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "ابن الهيثم وعلم البصريات — نشأ العالم الحسن بن الهيثم في مدينة البصرة في القرن العاشر الميلادي واشتهر ببحوثه في الضوء. كان الاعتقاد السائد قديما أن العين ترسل أشعة غير مرئية نحو الأشياء فتبصرها. شكك ابن الهيثم في هذا الرأي واعتمد على التجربة العملية والملاحظة الدقيقة لاختباره. أثبت بتجاربه أن الإبصار يحدث عندما ينعكس الضوء عن الأجسام ويدخل إلى العين. ودرس انتقال الضوء في خطوط مستقيمة عبر ثقب صغير داخل حجرة مظلمة. لاحظ أن المشهد الخارجي يظهر مقلوبا على الجدار المقابل للثقب، وهي الفكرة التي مهدت لظهور الكاميرا لاحقا. جمع ابن الهيثم خلاصة أبحاثه في كتابه الشهير «المناظر» الذي ظل مرجعا علميا لقرون طويلة.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B20. File name: `level5_hydration_body_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "الماء وتوازن الجسم — يشكل الماء أكثر من نصف وزن جسم الإنسان ويدخل في عمل جميع الخلايا والأنسجة. يعتمد الدم على الماء لنقل الأكسجين والعناصر الغذائية إلى مختلف أعضاء الجسم. كما يحافظ الماء على اعتدال حرارة الجسم عن طريق التعرق أثناء المجهود البدني أو الحر. وعندما يفقد الجسم سوائله دون تعويض يظهر الإرهاق والصداع ويقل التركيز الذهني. ليس الشعور بالعطش دائما أول علامة على حاجة الجسم إلى الماء، بل قد يتأخر أحيانا. لذلك ينصح الأطباء بشرب الماء بانتظام طوال اليوم ولا سيما عند ممارسة الرياضة.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B21. File name: `level5_submarine_cables_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "كابلات الإنترنت تحت المحيطات — يظن كثير من الناس أن اتصالات الإنترنت العالمية تنتقل أساسا عبر الأقمار الصناعية في الفضاء. والحقيقة أن أكثر من خمسة وتسعين في المئة من البيانات العابرة للقارات تمر عبر كابلات بحرية في قاع المحيطات. تحتوي هذه الكابلات على ألياف بصرية مصنوعة من خيوط زجاجية نقية لا يتجاوز سمك الواحد منها سمك الشعرة. تنقل هذه الخيوط الرسائل والصور ومقاطع الفيديو على هيئة نبضات ضوئية فائقة السرعة. يحيط المهندسون هذه الألياف بطبقات متينة من الفولاذ والبلاستيك لحمايتها من ضغط الأعماق ومراسي السفن. وتتولى سفن متخصصة مد هذه الخطوط ببطء ودقة عبر آلاف الكيلومترات بين السواحل. وبفضل هذه الشبكة الخفية تصل المعلومات بين أطراف العالم في أجزاء قليلة من الثانية.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B22. File name: `level5_arabic_calligraphy_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "تطور الخط العربي — يتميز الحرف العربي باتصال أشكاله ومرونة امتداده، مما أتاح للخطاطين ابتكار أساليب فنية متنوعة عبر القرون. يمثل الخط الكوفي أحد أقدم الخطوط العربية، ويمتاز بزواياه القائمة وتناسقه الهندسي الواضح في العمارة. أما خط النسخ فاشتهر بوضوح حروفه وتوازن مسافاته، فصار الخط المفضل لنسخ الكتب وتدوين العلوم. وللكتابة اليومية السريعة انتشر خط الرقعة لأن حروفه قصيرة ومختصرة ولا تحتاج إلى زخرفة. اعتمد الخطاطون قديما على أقلام القصب المجفف، وكانوا يقصون رأس القلم بزاوية محددة تناسب نوع الخط. كما ابتكروا نظام النقاط لضبط نسبة طول كل حرف وعرضه بدقة متناهية. وفي العصر الحديث انتقل هذا التراث إلى التصميم الرقمي ليظهر الحرف العربي واضحا على الشاشات.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B23. File name: `level5_migratory_birds_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "بوصلة الطيور المهاجرة — تقطع ملايين الطيور المهاجرة كل عام آلاف الكيلومترات بحثا عن الدفء والغذاء الوفير. لا تضل هذه الطيور طريقها لأنها تجمع بين عدة وسائل طبيعية لتحديد الاتجاه. فهي تسترشد بموقع الشمس نهارا وبمواقع النجوم ليلا، كما تستشعر المجال المغناطيسي للأرض. وتستفيد الطيور الكبيرة مثل اللقلق من تيارات الهواء الدافئ الصاعدة لتحلق طويلا بأقل مجهود عضلي. وتطير بعض الأسراب في تشكيل منتظم يقلل مقاومة الهواء عن الطيور التي تتبع القائد. وتمثل البحيرات والواحات على طول المسار محطات راحة ضرورية تتزود فيها الطيور بالطاقة قبل إكمال الرحلة.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### B24. File name: `level5_aflaj_water_cover.<ext>`

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app, illustrating this short Arabic text: "الأفلاج وهندسة المياه — ابتكر سكان شبه الجزيرة العربية منذ قرون نظام الأفلاج لنقل المياه في المناطق الجافة دون مضخات. يبدأ الفلج من البئر الأم التي يحفرها الأهالي عند سفح الجبل للوصول إلى مخزون المياه الجوفية النقية. يمتد الماء بعد ذلك داخل نفق تحت الأرض بانحدار خفيف محسوب بدقة ليجري بفعل الجاذبية وحدها. يحمي هذا النفق الجوفي المياه من حرارة الشمس المرتفعة فيقل التبخر خلال رحلتها الطويلة. وعندما يصل الفلج إلى القرية يجعل الأهالي أول المجرى لمياه الشرب ثم تتفرع القنوات لري المزارع والبساتين. اعتمد الأهالي قديما على حركة الظل نهارا ومواقع النجوم ليلا لتقسيم حصص الري بعدل بين المزارعين. وما زال كثير من هذه الأفلاج يتدفق حتى اليوم شاهدا على براعة الهندسة المائية العربية.". Show the main scene with teenage characters where relevant. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

## Report back

A table with every step (A1..A48, B1..B24): file name, duration or size, and any problem (wrong voice, cut-off speech, text inside an image, failed run).
