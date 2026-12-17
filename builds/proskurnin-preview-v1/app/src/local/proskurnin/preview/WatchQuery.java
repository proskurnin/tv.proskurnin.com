package local.proskurnin.preview;

import java.util.Locale;
import java.util.regex.*;

/** Keep free-text hints local until the viewer explicitly chooses a catalog search. */
final class WatchQuery {
    private static final Pattern SERVICE=Pattern.compile(
        "(?iu)\\b(?:в |на |через )?(кинопоиск[еа]?|иви|ivi|okko|окко|premier|премьер[еа]?|kion|кион[еа]?|wink|винк[еа]?|zona|зон[ае]|lazymedia)\\b");
    final String service,terms;
    WatchQuery(String q){
        String text=q.toLowerCase(Locale.ROOT).replace('ё','е');
        Matcher m=SERVICE.matcher(text);
        String s=m.find()?m.group(1):"";
        service=s.isEmpty()?"":s.startsWith("кинопоиск")?"Кинопоиск":s.matches("иви|ivi")?"Иви":
            s.matches("okko|окко")?"Okko":s.matches("premier|премьер.*")?"PREMIER":
            s.matches("kion|кион.*")?"KION":s.matches("wink|винк.*")?"Wink":s.matches("zona|зон.")?"Zona":"LazyMedia";
        terms=m.replaceAll(" ").replaceAll("[^\\p{L}\\p{N}]+"," ")
            .replaceAll("\\b(?:позавчера|вчера|сегодня|(?:на |за |в )?(?:прошлой неделе|прошлую неделю|этой неделе|эту неделю|последнюю неделю|последние (?:7|семь) дней|прошлом месяце|прошлый месяц|этом месяце|этот месяц))\\b"," ")
            .replaceAll("\\b(?:что|ч[её]|я|мы|мне|мой|мои|где|когда|како[ейю]|какие|которы[ей]|которую|был[аио]?|это|фильм[аы]?|кино|сериал[ыа]?|истори[яю]|просмотр[аыов]*|покажи|показать|найди|найти|забыл[аи]?|название|помоги|вспомнить|пересмотреть|смотрел[аи]?|видел[аи]?|на|в|за|из|с|у)\\b"," ")
            .replaceAll("\\s+"," ").trim().replaceFirst("^про ","");
    }
    boolean matches(String title,String description){
        if(terms.isEmpty())return true;
        String value=MovieIdentity.normalize(title+" "+description);
        for(String word:terms.split(" ")){
            if(word.length()<=2&&!Character.isDigit(word.charAt(0)))continue;
            String stem=word.length()>=6?word.substring(0,word.length()-2):word;
            if(!value.contains(MovieIdentity.normalize(stem)))return false;
        }
        return true;
    }
}
