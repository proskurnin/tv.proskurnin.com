import json,sys,tempfile,unittest
from pathlib import Path
from unittest.mock import patch
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'integrations/server'))
import us_api_worker as worker

class Subscribers(unittest.TestCase):
    def item(self,key,at=1):
        return dict(id=key,snippet=dict(resourceId=dict(channelId='UCIJ1iB_5TQf-NUCkzrvXn4w'),
                    publishedAt='2026-01-01T00:00:%02dZ'%at),
                    subscriberSnippet=dict(title='Test\nUser',channelId='UC'+'a'*22))

    def test_order_duplicates_and_missing_name(self):
        unknown=self.item('second',2)
        unknown.pop('subscriberSnippet')
        wrong=self.item('other')
        wrong['snippet']['resourceId']['channelId']='other'
        now=1767225610
        data=dict(items=[unknown,self.item('first'),wrong,self.item('first'),{},self.item('future',12)])
        events=worker.subscriber_feed(data,now)['events']
        self.assertEqual([e['name'] for e in events],['Test User',''])
        self.assertEqual(events[1]['channel'],'')
        self.assertNotIn('first',json.dumps(events))
        self.assertFalse(worker.subscriber_feed(data,now+86403)['events'])

    def test_failure_cached_separately(self):
        with tempfile.TemporaryDirectory() as d:
            w=worker.Worker({},Path(d)/'cache')
            with patch.object(w,'subscriber_access',return_value='placeholder'),patch.object(worker,'request_json',side_effect=worker.ApiError('provider_auth')) as fetch:
                self.assertIsNone(w.subscribers())
                self.assertIsNone(w.subscribers())
                self.assertEqual(fetch.call_count,1)
                self.assertFalse(list(w.directory.iterdir()))

    def test_refresh_in_memory(self):
        with tempfile.TemporaryDirectory() as d:
            w=worker.Worker({},Path(d)/'cache')
            self.assertIsNone(w.subscribers())
            path=Path(d)/'oauth-token.json'
            path.write_text(json.dumps(dict(scope='https://www.googleapis.com/auth/youtube.readonly',
                client_id='example',client_secret='mock',refresh_token='placeholder',expires_at=1)))
            with patch('urllib.request.build_opener') as opener:
                opener.return_value.open.return_value.__enter__.return_value.read.return_value=b'{"access_token":"demo","expires_in":3600}'
                self.assertEqual(w.subscriber_access(10),'demo')
                self.assertEqual(w.subscriber_access(20),'demo')
                self.assertEqual(opener.call_count,1)
                self.assertNotIn('demo',path.read_text())

    def test_only_requested_fresh_counter_includes_subscriptions(self):
        from unittest.mock import Mock
        handler=Mock()
        handler.authorized.return_value=True
        handler.path='/v1/youtube/channel?interval=300'
        service=handler.server.worker
        service.subscribers.return_value={'as_of':100,'events':[]}
        for headers,stale,wanted in [({},False,False),({'X-TV-Subscribers':'1'},True,False),({'X-TV-Subscribers':'1'},False,True)]:
            handler.headers=headers
            service.youtube.return_value={'subscriber_count':42,'stale':stale}
            worker.Handler.do_GET(handler)
            status,body=handler.reply.call_args.args
            self.assertEqual(status,200)
            self.assertEqual('subscribers' in body,wanted)
            self.assertEqual(body['subscriber_count'],42)
        service.subscribers.assert_called_once()

class ChannelLookup(unittest.TestCase):
    def test_helper_cache_quota_and_stale(self):
        with tempfile.TemporaryDirectory() as d:
            w=worker.Worker({'youtube_api_key':'fixture'},Path(d)/'cache')
            valid=dict(channel_id='UCIJ1iB_5TQf-NUCkzrvXn4w',title='Test',fetched_at=1800000000,
                       hidden=False,subscriber_count=12,rounded=True,handle='@ProskurninLife')
            with patch.object(Path,'is_file',return_value=True), patch.object(worker.subprocess,'run') as run, \
                    patch.object(worker.time,'time',return_value=1800000000) as clock:
                run.return_value.returncode=0
                run.return_value.stdout=json.dumps(valid).encode()
                self.assertEqual(w.youtube(300)['subscriber_count'],12)
                self.assertNotIn('fixture',str(run.call_args.args))
                self.assertEqual(run.call_args.kwargs['input'],b'fixture')
                self.assertFalse(w.youtube(300)['stale'])
                self.assertEqual(run.call_count,1)
                clock.return_value+=301
                run.return_value.returncode=2
                self.assertTrue(w.youtube(300)['stale'])
                clock.return_value+=301
                self.assertEqual(w.youtube(300)['error'],'quota_or_rate_limit')
                self.assertEqual(run.call_count,2)
