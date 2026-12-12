// Arabic names of the clubs (as beIN, Thmanyah, btolat and korascore write them, with the common spellings),
// keyed by ESPN's name as lib/goals.ts `en()` writes it. Used to find which match an Arabic title is about.
export const AR_NAMES: Record<string, string[]> = {
  // England
  "afc bournemouth": ["بورنموث"], "arsenal": ["ارسنال", "آرسنال"], "aston villa": ["استون فيلا"], "brentford": ["برينتفورد"],
  "brighton hove albion": ["برايتون"], "chelsea": ["تشيلسي", "تشلسي"], "coventry city": ["كوفنتري"], "crystal palace": ["كريستال بالاس"],
  "everton": ["ايفرتون"], "fulham": ["فولهام"], "hull city": ["هال سيتي"], "ipswich town": ["ابسويتش"], "leeds united": ["ليدز"],
  "liverpool": ["ليفربول"], "manchester city": ["مانشستر سيتي"], "manchester united": ["مانشستر يونايتد"], "newcastle united": ["نيوكاسل"],
  "nottingham forest": ["نوتنغهام", "نوتينغهام", "نوتنجهام"], "sunderland": ["سندرلاند"], "tottenham hotspur": ["توتنهام"],
  "west ham united": ["وست هام"], "wolverhampton wanderers": ["وولفرهامبتون", "ولفرهامبتون"], "burnley": ["بيرنلي"], "leicester city": ["ليستر"],
  "southampton": ["ساوثهامبتون"],
  // Spain
  "alaves": ["الافيس", "ألافيس"], "athletic club": ["اتلتيك بلباو", "أتلتيك بلباو", "اتلتيك"], "atletico madrid": ["اتلتيكو مدريد", "أتلتيكو مدريد", "اتليتكو مدريد"],
  "barcelona": ["برشلونه", "برشلونة"], "celta vigo": ["سيلتا فيغو", "سلتا فيغو", "سيلتا"], "deportivo": ["ديبورتيفو"], "elche": ["التشي", "إلتشي"],
  "espanyol": ["اسبانيول", "إسبانيول"], "getafe": ["خيتافي"], "levante": ["ليفانتي"], "malaga": ["مالقا", "ملقا"], "osasuna": ["اوساسونا", "أوساسونا"],
  "racing santander": ["راسينغ سانتاندير", "راسينج سانتاندير"], "rayo vallecano": ["رايو فاليكانو"], "real betis": ["ريال بيتيس", "بيتيس"],
  "real madrid": ["ريال مدريد"], "real sociedad": ["ريال سوسيداد", "ريال سوسييداد"], "sevilla": ["اشبيليه", "إشبيلية", "اشبيلية"],
  "valencia": ["فالنسيا"], "villarreal": ["فياريال"], "girona": ["جيرونا"], "mallorca": ["مايوركا"],
  // Italy
  "ac milan": ["ميلان"], "as roma": ["روما"], "atalanta": ["اتالانتا", "أتالانتا"], "bologna": ["بولونيا"], "cagliari": ["كالياري"], "como": ["كومو"],
  "fiorentina": ["فيورنتينا"], "frosinone": ["فروزينوني"], "genoa": ["جنوى", "جنوي"], "internazionale": ["انتر ميلان", "إنتر ميلان", "الانتر", "إنتر"],
  "juventus": ["يوفنتوس"], "lazio": ["لاتسيو"], "lecce": ["ليتشي"], "monza": ["مونزا"], "napoli": ["نابولي"], "parma": ["بارما"], "sassuolo": ["ساسولو"],
  "torino": ["تورينو"], "udinese": ["اودينيزي", "أودينيزي"], "venezia": ["فينيسيا", "فينيتسيا"],
  // Germany
  "1 fc union berlin": ["يونيون برلين"], "bayer leverkusen": ["ليفركوزن", "باير ليفركوزن"], "bayern munich": ["بايرن ميونخ", "بايرن ميونيخ", "بايرن"],
  "borussia dortmund": ["دورتموند", "بوروسيا دورتموند"], "borussia monchengladbach": ["مونشنغلادباخ", "مونشنجلادباخ", "غلادباخ"],
  "eintracht frankfurt": ["فرانكفورت", "اينتراخت فرانكفورت"], "fc augsburg": ["اوغسبورغ", "أوغسبورغ", "اوجسبورج"], "fc cologne": ["كولن", "كولونيا"],
  "hamburg sv": ["هامبورغ", "هامبورج"], "mainz": ["ماينز"], "rb leipzig": ["لايبزيغ", "لايبزيج"], "sc freiburg": ["فرايبورغ", "فرايبورج"],
  "sc paderborn 07": ["بادربورن"], "sv elversberg": ["الفيرسبيرغ", "إلفرسبيرغ"], "schalke 04": ["شالكه"], "tsg hoffenheim": ["هوفنهايم"],
  "vfb stuttgart": ["شتوتغارت", "شتوتجارت"], "werder bremen": ["فيردر بريمن", "بريمن"], "vfl wolfsburg": ["فولفسبورغ"],
  // France
  "aj auxerre": ["اوكسير", "أوكسير"], "as monaco": ["موناكو"], "angers": ["انجيه", "أنجيه"], "brest": ["بريست"], "le havre ac": ["لوهافر"],
  "le mans": ["لومان"], "lens": ["لانس"], "lille": ["ليل"], "lorient": ["لوريان"], "lyon": ["ليون"], "marseille": ["مارسيليا"], "nice": ["نيس"],
  "paris fc": ["باريس اف سي"], "paris saint germain": ["باريس سان جيرمان", "باريس"], "stade rennais": ["رين", "رين الفرنسي"], "strasbourg": ["ستراسبورغ"],
  "toulouse": ["تولوز"], "troyes": ["تروا"], "nantes": ["نانت"],
  // Saudi Arabia
  "abha": ["ابها", "أبها"], "al ahli": ["الاهلي"], "al diriyah": ["الدرعيه"], "al ettifaq": ["الاتفاق"], "al faisaly": ["الفيصلي"], "al fateh": ["الفتح"],
  "al fayha": ["الفيحاء"], "al hazem": ["الحزم"], "al hilal": ["الهلال"], "al ittihad": ["الاتحاد"], "al khaleej": ["الخليج"], "al kholood": ["الخلود"],
  "al nassr": ["النصر"], "al qadsiah": ["القادسيه"], "al riyadh": ["الرياض"], "al shabab": ["الشباب"], "al taawoun": ["التعاون"], "neom sc": ["نيوم"],
  // Asia's other regulars (AFC Champions League)
  "al gharafa": ["الغرافه", "الغرافة"], "al sadd": ["السد"], "al duhail": ["الدحيل"], "al rayyan": ["الريان"], "al wakrah": ["الوكره"],
  "al ain": ["العين"], "al wahda": ["الوحده"], "shabab al ahli": ["شباب الاهلي"], "sharjah": ["الشارقه"], "al wasl": ["الوصل"],
  "al quwa al jawiya": ["القوه الجويه"], "al shorta": ["الشرطه"], "al zawraa": ["الزوراء"], "persepolis": ["برسبوليس"],
  "esteghlal": ["استقلال طهران", "الاستقلال"], "tractor": ["تراكتور"], "sepahan": ["سباهان"], "pakhtakor": ["باختاكور"], "nasaf": ["ناساف"],
  // Europe's other regulars
  "benfica": ["بنفيكا"], "fc porto": ["بورتو"], "porto": ["بورتو"], "sporting cp": ["سبورتينغ لشبونة", "سبورتنغ لشبونة", "سبورتينج"], "psv eindhoven": ["ايندهوفن", "آيندهوفن"],
  "ajax amsterdam": ["اياكس", "أياكس"], "ajax": ["اياكس"], "feyenoord rotterdam": ["فينورد"], "galatasaray": ["غلطة سراي", "جالطة سراي"], "fenerbahce": ["فنربخشة", "فنربخشه"],
  "club brugge": ["كلوب بروج", "بروج"], "celtic": ["سلتيك"], "rangers": ["رينجرز"], "bodo glimt": ["بودو غليمت", "بودو جليمت"], "olympiacos": ["اولمبياكوس"],
  "shakhtar donetsk": ["شاختار"], "red bull salzburg": ["سالزبورغ"], "slavia prague": ["سلافيا براغ"], "sparta prague": ["سبارتا براغ"],
  "dinamo zagreb": ["دينامو زغرب"], "copenhagen": ["كوبنهاغن"], "union st gilloise": ["سانت جيلواز", "يونيون سانت جيلواز"], "qarabag": ["قره باغ"],
  "pafos": ["بافوس"], "kairat almaty": ["كايرات"], "omonia nicosia": ["اومونيا", "أومونيا نيقوسيا"], "viking fk": ["فايكينغ", "فايكينج"],
};

/** Arabic text with the forms that vary folded: hamzas, alef maqsura, ta marbuta, doubled ya, tatweel and marks. */
export function foldAr(s: string): string {
  return s.replace(/ـ/g, "").replace(/[ً-ْ]/g, "").replace(/[أإآ]/g, "ا").replace(/ى/g, "ي").replace(/ة/g, "ه").replace(/ي{2,}/g, "ي").replace(/\s+/g, " ").trim();
}
