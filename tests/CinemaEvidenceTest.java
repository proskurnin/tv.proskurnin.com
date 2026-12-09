package local.proskurnin.preview;
public class CinemaEvidenceTest {
 public static void main(String[] args){
  if(!CinemaEvidence.status("no_matches","found",true).equals("Карточка найдена"))throw new AssertionError("public card");
  if(!CinemaEvidence.access("").equals("Просмотр не подтверждён"))throw new AssertionError("card is not playback");
  if(!CinemaEvidence.access("подписка").startsWith("По каталогу:"))throw new AssertionError("catalog attribution");
  if(!CinemaEvidence.status("timeout","error",false).equals("Приложение не ответило"))throw new AssertionError("timeout is not absence");
  if(!CinemaEvidence.status("pending","pending",false).equals("Ищем карточку…"))throw new AssertionError("pending search");
  if(!CinemaEvidence.status("pending","no_matches",false).equals("Точное совпадение не найдено"))throw new AssertionError("server answer does not wait for the app");
  if(!CinemaEvidence.status("error","no_matches",false).equals("Точное совпадение не найдено"))throw new AssertionError("app error does not hide server answer");
  if(!CinemaEvidence.status("found","no_matches",true).equals("Карточка найдена"))throw new AssertionError("app match upgrades the tile");
  if(!CinemaEvidence.status("pending","unsupported",false).equals("Ищем карточку…"))throw new AssertionError("app-only cinema waits for the app");
  if(!CinemaEvidence.status("error","unsupported",false).equals("Не удалось проверить"))throw new AssertionError("app-only cinema error");
  if(!CinemaEvidence.status("found","error",true).equals("Карточка найдена"))throw new AssertionError("native survives web failure");
  if(!CinemaEvidence.status("no_matches","found_unverified",true).equals("Карточка найдена · не проверена"))throw new AssertionError("unverified public card is marked");
  if(!CinemaEvidence.status("timeout","no_matches",false).equals("Точное совпадение не найдено"))throw new AssertionError("server answer beats app timeout");
  System.out.println("CinemaEvidence: independent card, catalog, timeout and pending states passed");
 }
}
