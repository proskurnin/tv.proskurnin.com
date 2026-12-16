package local.proskurnin.preview;
public class MovieQueryTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        MovieQuery trilogy=new MovieQuery("Покажи мне все части фильма «Назад в будущее»!");
        check(trilogy.canExpand() && trilogy.matches("Назад в будущее"));
        check(trilogy.collectionName("Назад в будущее (Коллекция)"));
        MovieQuery part=new MovieQuery("Назад в будущее 2");
        check(!part.canExpand() && part.matches("Назад в будущее: Часть II"));
        check(!part.matches("Назад в будущее 3"));
        check(new MovieQuery("Назад в будущее 1").matches("Назад в будущее"));
        MovieQuery year=new MovieQuery("Назад в будущее (1985)");
        check(!year.canExpand() && year.year.equals("1985") && year.matches("Назад в будущее"));
        check(new MovieQuery("Back to the Future Part III").matches("Back to the Future 3"));
        System.out.println("MovieQuery passed");
    }
}
