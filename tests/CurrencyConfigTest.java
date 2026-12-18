package local.proskurnin.preview;
public class CurrencyConfigTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  for(String path:new String[]{"rates","rates?date=2026-12-17","rates?base=BTC&quote=USD","rates?base=ETH&quote=EUR&date=2026-12-16"})check(CurrencyConfig.rateEndpoint(path));
  for(String path:new String[]{"rates?","rates/foo","rates?base=USD&quote=USD","rates?base=XXX&quote=USD","rates?date=../../","rates?base=BTC&quote=USD&x=1"})check(!CurrencyConfig.rateEndpoint(path));
  check(CurrencyConfig.ageMillis("Coinbase","Coinbase",false,299,false)==299000);
  check(CurrencyConfig.ageMillis("Coinbase","Coinbase",false,3600,true)==3600000);
  for(long age:new long[]{-1,300,301})try{CurrencyConfig.ageMillis("Coinbase","Coinbase",false,age,false);throw new AssertionError();}catch(IllegalArgumentException ok){}
  try{CurrencyConfig.ageMillis("CBR","CBR",true,1,false);throw new AssertionError();}catch(IllegalArgumentException ok){}
  try{CurrencyConfig.ageMillis("CBR","Coinbase",false,1,false);throw new AssertionError();}catch(IllegalArgumentException ok){}
  check(CurrencyConfig.parse(null).size()==4);check(CurrencyConfig.parse("").isEmpty());
  check(CurrencyConfig.parse("USD:RUB,USD:RUB,RUB:RUB,INVALID:USD,ETH:EUR").toString().equals("[USD:RUB, ETH:EUR]"));
  check(CurrencyConfig.parse("BTC:USD,EUR:RUB,CNY:USD,ETH:EUR,SOL:USD").size()==4);
  check(!CurrencyConfig.key("BTC:RUB","Coinbase").equals(CurrencyConfig.key("BTC:USD","Coinbase")));
  check(!CurrencyConfig.key("USD:RUB","CBR").equals(CurrencyConfig.key("USD:RUB","Coinbase")));
  check(CurrencyConfig.delta(.0001,.5,"₽").equals("▲ +0,0001 ₽"));check(CurrencyConfig.delta(0,.5,"₽").equals("—"));
  check(CurrencyConfig.symbol("RUB").equals("₽"));System.out.println("CurrencyConfigTest passed");
 }
}
