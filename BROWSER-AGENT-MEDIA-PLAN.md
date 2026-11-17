# Media generation plan for a browser agent (Google AI Studio)

Goal: produce narration audio and one cover image per story for an Arabic reading app. You only generate and download files. Do not edit any app code.

## Rules

- Use the Google AI Studio account that is already signed in. Never enter passwords, never create API keys, never enable Google Drive saving; if asked, choose "Cancel and use Temporary chat".
- Do the steps strictly in the order below. The downloads are matched to stories by download ORDER, so never skip, repeat, or reorder a step. If a step fails, stop and report which step number failed.
- After every download, write down the exact file name Chrome saved, next to the step number.
- If you see a quota/limit message or a CAPTCHA, stop and report it.

## Part A - Audio (6 steps total: 2 per story)

Open https://aistudio.google.com/generate-speech and click "Create new dialog" (model must be Gemini 3.8 Flash TTS).
One-time setup:
1. Click the speaker card on the right, choose the voice **Lumi** (category Tutor, "Warm and approachable"). Close the panel.
2. Click "Style", type this into "Describe the voice style" and press Enter, then Escape:
   `Calm, clear Arabic teacher reading Modern Standard Arabic aloud to a teenage learner. Pronounce every short vowel exactly as written. Moderate pace. Pause for a full second after each sentence.`

For each audio step: click the speech text box, press Ctrl+A, paste the text exactly as given (keep every diacritic and period), press Ctrl+Enter, wait until the player shows a duration, pause playback, click the Download icon next to the player.

### Audio step 1: level1_cycling - story

```
رَكِبَ طَارِقٌ دَرَّاجَتَهُ فِي الصَّبَاحِ. تَسَابَقَ مَعَ صَدِيقِهِ عَبْرَ المَمَرِّ الطَّوِيلِ. وَصَلَ الاثْنَانِ مَعًا إِلَى خَطِّ النِّهَايَةِ. شَرِبَا مَاءً بَارِدًا وَتَبَادَلَا التَّهَانِيَ.
```

### Audio step 2: level1_cycling - dictation

```
حَمَلَ طَارِقٌ خُوذَتَهُ قَبْلَ السِّبَاقِ. مَشَى الصَّدِيقَانِ بِهُدُوءٍ بَعْدَ التَّعَبِ. شَكَرَ الجُمْهُورُ اللَّاعِبِينَ عَلَى رُوحِهِمُ الرِّيَاضِيَّةِ.
```

### Audio step 3: level2_robot - story

```
صَمَّمَتْ سَارَةُ بَرْنَامَجًا يُنَظِّمُ كُتُبَ المَكْتَبَةِ. يَقْرَأُ البَرْنَامَجُ رَمْزَ الكِتَابِ بِالكَامِيرَا. ثُمَّ يُحَدِّدُ الرَّفَّ المُنَاسِبَ فِي ثَوَانٍ مَعْدُودَةٍ. اسْتَفَادَ الطُّلَّابُ مِنْ هَذِهِ الفِكْرَةِ الذَّكِيَّةِ.
```

### Audio step 4: level2_robot - dictation

```
كَتَبَتْ سَارَةُ الشَّفْرَةَ البَرْمَجِيَّةَ بِدِقَّةٍ. أُعْجِبَ الأُسْتَاذُ بِالتَّجْرِبَةِ النَّاجِحَةِ. التَّقْنِيَةُ الحَدِيثَةُ تُسَاعِدُنَا فِي تَوْفِيرِ الوَقْتِ.
```

### Audio step 5: level3_valley - story

```
تسلّق الكشّافة التلّة الصخرية قبل شروق الشمس. شاهدوا الضباب ينسحب ببطء من عمق الوادي. سجّل كل واحد منهم ملاحظاته عن النباتات البريّة. وعادوا إلى المخيم بخرائط دقيقة ومشاهدات ممتعة.
```

### Audio step 6: level3_valley - dictation

```
رسم الفريق خريطة واضحة لمسار الوادي. تأمل الأصدقاء انسياب الماء بين الصخور. الاستعداد الجيد يجعل المغامرة آمنة ومفيدة.
```

## Part B - Cover images (one per story)

Open https://aistudio.google.com/prompts/new_chat?model=gemini-nano-banana-2.1 . In the right panel set Output format = "Images only". Remove "Grounding with Google Search" if present. Use the same chat for all images.

For each step: paste the prompt, press Ctrl+Enter, wait until the image appears (can take 1-2 minutes), then download it (hover the image, click Download).

### Image step 1: level1_cycling

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app. Scene: two teenage friends racing bicycles side by side along a long tree-lined path in the morning, crossing the finish line together, then sharing cold water. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### Image step 2: level2_robot

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app. Scene: a teenage girl in a school library holding a phone whose camera scans a book code, while a screen shows the right shelf lighting up; students around her look impressed. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

### Image step 3: level3_valley

```
Wide 16:9 flat editorial illustration for a teen Arabic reading app. Scene: a group of teenage scouts on a rocky hilltop at sunrise, mist slowly drifting out of a deep valley below, one of them writing notes about wild plants in a notebook. Calm, warm palette of cream, cobalt blue and muted terracotta, soft shapes, modern and grown-up, not cartoonish. Absolutely no text, letters, numbers or logos anywhere in the image.
```

## Report back

A table: step (Audio 1..N, Image 1..N), textId, saved file name, duration or size, and any problem (wrong voice, cut-off speech, text in the image, failed run).
