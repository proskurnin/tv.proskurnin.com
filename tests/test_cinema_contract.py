import sys,unittest
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'integrations/server'))
from cinema_contract import validate,verified,safe_url
class CinemaContractTest(unittest.TestCase):
 def setUp(self):
  self.body=dict(id=105,title='Назад в будущее',original_title='Back to the Future',year='1985',provider='ivi')
  self.url='https://www.ivi.ru/watch/90324'
  self.data=dict(url=self.url,title='Назад в будущее',year='1985')
  self.response={'output':[{'type':'web_search_call','status':'completed','action':{'sources':[{'url':self.url}]}}]}
 def test_real_source_and_identity_required(self):
  self.assertTrue(verified(self.body,self.data,self.response)['found'])
  self.assertFalse(verified(self.body,self.data,{'output':[]})['found'])
  self.assertFalse(verified(self.body,dict(self.data,year='1989'),self.response)['found'])
  self.assertFalse(verified(self.body,dict(self.data,title='Другой фильм'),self.response)['found'])
 def test_auth_redirects_and_unknown_hosts_rejected(self):
  for url in ['http://ivi.ru/watch/1','https://ivi.ru.evil.test/watch/1','https://ivi.ru@evil.test/watch/1','https://ivi.ru/watch/1?redirect=http://evil.test','https://ivi.ru/auth','intent://movie','https://ivi.ru:bad/watch/1']:
   self.assertFalse(safe_url(url,'ivi'),url)
 def test_no_unbounded_or_account_payload(self):
  for body in [dict(self.body,history=['private']),dict(self.body,provider='arbitrary'),dict(self.body,title='x'*161)]:
   with self.assertRaises(ValueError):validate(body)

class OfficialPageTest(unittest.TestCase):
 def test_movie_identity_must_match(self):
  from cinema_contract import page_matches
  import json
  body=dict(title='Назад в будущее',original_title='Back to the Future',year='1985')
  def html(**changes):
   data=dict({'@type':'Movie','name':'Back to the Future','datePublished':'1985-07-03'},**changes)
   return '<script type="application/ld+json">'+json.dumps(data)+'</script>'
  self.assertTrue(page_matches(body,html()))
  self.assertFalse(page_matches(body,html(datePublished='1989')))
  self.assertFalse(page_matches(body,html(name='Another film')))
  self.assertFalse(page_matches(body,html(**{'@type':'Article'})))
  self.assertFalse(page_matches(body,'Back to the Future 1985'))

 def test_ivi_video_upload_date_is_not_release_year(self):
  from cinema_contract import page_matches
  body=dict(title='Назад в будущее',original_title='Back to the Future',year='1985',provider='ivi')
  page='<title>Фильм Назад в будущее (1985): описание</title><script type="application/ld+json">{"@type":"VideoObject","name":"Назад в будущее","uploadDate":"2019-04-01"}</script>'
  self.assertTrue(page_matches(body,page))
  self.assertFalse(page_matches(body,page.replace('(1985)','(1989)')))
  self.assertFalse(page_matches(dict(body,provider='wink'),page))

class SingleLookupTest(unittest.TestCase):
 body=dict(id=27205,title='Начало',original_title='Inception',year='2010')
 def test_canonical_trims_tails_and_rejects_foreign(self):
  from cinema_contract import canonical
  self.assertEqual(canonical('https://okko.tv/movie/inception/play?from=x#a','okko'),'https://okko.tv/movie/inception/')
  self.assertEqual(canonical('https://wink.ru/movies/nachalo-year-2010/watch-online','wink'),'https://wink.ru/movies/nachalo-year-2010/')
  self.assertEqual(canonical('https://kion.ru/film/nachalo-2010/aktery/','kion'),'https://kion.ru/film/nachalo-2010/')
  self.assertEqual(canonical('https://kion.ru/video/movie/123','kion'),'https://kion.ru/video/movie/123/')
  for url,p in [('http://okko.tv/movie/x','okko'),('https://okko.tv.evil.test/movie/x','okko'),('https://okko.tv/','okko'),('https://okko.tv/movie/x','ivi'),(None,'okko')]:
   self.assertEqual(canonical(url,p),'',url)
 def test_card_title_and_year(self):
  from cinema_contract import card_ok
  self.assertTrue(card_ok(dict(title='Начало (2010)',year='2010'),self.body))
  self.assertTrue(card_ok(dict(title='Inception',year='2011'),self.body))
  self.assertFalse(card_ok(dict(title='Начало',year='2014'),self.body))
  self.assertFalse(card_ok(dict(title='Конец',year='2010'),self.body))
 def test_page_verdict(self):
  from cinema_contract import page_verdict
  import json
  page=lambda d:'<script type="application/ld+json">'+json.dumps(d)+'</script>'
  b=dict(self.body,provider='kion')
  self.assertIs(page_verdict(b,page({'@type':'Movie','name':'Начало','datePublished':'2010'})),True)
  self.assertIs(page_verdict(b,page({'@type':'Movie','name':'Другое','datePublished':'2010'})),False)
  self.assertIsNone(page_verdict(b,'<html>captcha</html>'))

class WorkerSingleLookupTest(unittest.TestCase):
 def test_one_ai_call_serves_all_cinemas(self):
  import tempfile,json,threading,us_api_worker as w
  calls=[]
  cards=[dict(provider='okko',url='https://okko.tv/movie/inception/play',title='Начало',year='2010'),
         dict(provider='kion',url='https://kion.ru/video/movie/123',title='Начало',year='2010'),
         dict(provider='ivi',url='https://evil.test/watch/1',title='Начало',year='2010'),
         dict(provider='wink',url='https://wink.ru/movies/remake',title='Начало',year='2024')]
  def fake(url,headers,data=None,timeout=25):
   calls.append(data);return {'status':'completed','output':[{'content':[{'type':'output_text','text':json.dumps({'cards':cards})}]}]}
  class Page:
   def __init__(s,html):s.html=html
   def __enter__(s):return s
   def __exit__(s,*a):pass
   def read(s,n):return s.html.encode()
  class Opener:
   def open(s,req,timeout):
    if 'kion' in req.full_url:return Page('<script type="application/ld+json">{"@type":"Movie","name":"Начало","datePublished":"2010"}</script>')
    raise OSError('403')
  old=w.request_json,w.urllib.request.build_opener
  w.request_json=fake;w.urllib.request.build_opener=lambda *a:Opener()
  try:
   with tempfile.TemporaryDirectory() as d:
    worker=w.Worker({'openai_api_key':'k'},w.Path(d))
    out={}
    def ask(p):out[p]=worker.cinema(dict(id=27205,title='Начало',original_title='Inception',year='2010',provider=p))
    ts=[threading.Thread(target=ask,args=(p,)) for p in ('kinopoisk','ivi','okko','premier','zona','kion','wink')]
    for t in ts:t.start()
    for t in ts:t.join()
  finally:w.request_json,w.urllib.request.build_opener=old
  self.assertEqual(len(calls),1)
  self.assertEqual(calls[0]['input'],'Фильм: «Начало» (Inception), 2010 год.')
  self.assertEqual((out['okko']['found'],out['okko']['verified'],out['okko']['url']),(True,False,'https://okko.tv/movie/inception/'))
  self.assertEqual((out['kion']['found'],out['kion']['verified']),(True,True))
  for p in ('ivi','wink','kinopoisk','premier','zona'):self.assertFalse(out[p]['found'],p)

class RobustnessTest(unittest.TestCase):
 def test_bounded_batch_without_sqlite(self):
  import tempfile,us_api_worker as w
  from unittest.mock import patch
  with tempfile.TemporaryDirectory() as d:
   k=w.Worker({},w.Path(d))
   body=dict(id=1,title='Test',original_title='Test',year='2010',provider='ivi')
   with patch.object(k,'cinema_saved',return_value=None) as read,patch.object(k,'cinema_store'),patch.object(k,'cinema_lookup',return_value={}) as lookup,patch.object(w.time,'time',return_value=1000) as clock:
    for provider in w.cinema_contract.PROVIDERS:
     self.assertFalse(k.cinema(dict(body,provider=provider))['found'])
    self.assertEqual((read.call_count,lookup.call_count),(1,1))
    clock.return_value+=31
    k.cinema(body)
    self.assertEqual(lookup.call_count,2)
    for ident in range(2,205):k.cinema(dict(body,id=ident))
    self.assertEqual(len(k.cinema_recent),200)
    self.assertFalse(k.cinema_films)

 def test_outage_is_not_repeated_for_every_cinema(self):
  import tempfile,threading,us_api_worker as w
  calls=[]
  def fail(url,h,data=None,timeout=25):calls.append(1);raise w.ApiError('provider_unavailable')
  old=w.request_json;w.request_json=fail
  try:
   with tempfile.TemporaryDirectory() as d:
    k=w.Worker({'openai_api_key':'k'},w.Path(d));errors=[]
    def ask(p):
     try:k.cinema(dict(id=1,title='Начало',original_title='Inception',year='2010',provider=p))
     except w.ApiError as e:errors.append(e.code)
    ts=[threading.Thread(target=ask,args=(p,)) for p in ('kinopoisk','ivi','okko','premier','zona','kion','wink')]
    [t.start() for t in ts];[t.join() for t in ts]
  finally:w.request_json=old
  self.assertEqual(len(calls),1);self.assertEqual(errors,['provider_unavailable']*7)
 def test_page_title_variants_and_release_year(self):
  from cinema_contract import page_verdict
  import json
  page=lambda d:'<script type="application/ld+json">'+json.dumps(d)+'</script>'
  b=dict(title='Начало',original_title='Inception',year='2010',provider='kion')
  self.assertIs(page_verdict(b,page({'@type':'Movie','name':'Начало (2010)','datePublished':'2010-07-22'})),True)
  self.assertIs(page_verdict(b,page({'@type':'Movie','name':'Начало','datePublished':'2011'})),True)
  self.assertIsNone(page_verdict(b,page({'@type':'Movie','name':'Начало','datePublished':'2018'})))
  self.assertIs(page_verdict(b,page({'@type':'Movie','name':'Довод','datePublished':'2020'})),False)

class LongMemoryTest(unittest.TestCase):
 def test_results_survive_restart_and_expire(self):
  import tempfile,json,us_api_worker as w
  calls=[]
  cards=[dict(provider='okko',url='https://okko.tv/movie/inception',title='Начало',year='2010')]
  def fake(url,h,data=None,timeout=25):calls.append(1);return {'status':'completed','output':[{'content':[{'type':'output_text','text':json.dumps({'cards':cards})}]}]}
  class Opener:
   def open(s,req,timeout):raise OSError('403')
  old=w.request_json,w.urllib.request.build_opener,w.time.time
  w.request_json=fake;w.urllib.request.build_opener=lambda *a:Opener()
  body=dict(id=27205,title='Начало',original_title='Inception',year='2010',provider='okko')
  try:
   with tempfile.TemporaryDirectory() as d:
    w.time.time=lambda:1_000_000.0
    self.assertTrue(w.Worker({'openai_api_key':'k'},w.Path(d)).cinema(body)['found'])
    w.time.time=lambda:1_000_000.0+300*86400   # new process, 300 days later
    r=w.Worker({'openai_api_key':'k'},w.Path(d)).cinema(dict(body,title='Начало (новый перевод)'))
    self.assertEqual((len(calls),r['found'],r['checked_at']),(1,True,1_000_000))
    w.time.time=lambda:1_000_000.0+366*86400
    w.Worker({'openai_api_key':'k'},w.Path(d)).cinema(body);self.assertEqual(len(calls),2)
    cards.clear();w.time.time=lambda:1_000_000.0+800*86400
    k=w.Worker({'openai_api_key':'k'},w.Path(d));self.assertFalse(k.cinema(body)['found'])
    w.time.time=lambda:1_000_000.0+850*86400;k.cinema(body);self.assertEqual(len(calls),3)
    w.time.time=lambda:1_000_000.0+861*86400;k.cinema(body);self.assertEqual(len(calls),4)
  finally:w.request_json,w.urllib.request.build_opener,w.time.time=old

if __name__=='__main__':unittest.main()
