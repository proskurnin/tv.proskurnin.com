package main

import (
	"encoding/json"
	"os/exec"
	"testing"
)

// Compare normalized reports and rejections with the existing Python gateway.
func TestPythonContract(t *testing.T) {
	cmd := exec.Command("python3", "-c", `
import json,sys
sys.path.insert(0,"..")
import device_status as status
cases=[]
def check(payload):
    try: result=status.validate(payload)
    except ValueError: result=None
    cases.append([payload,result])
def health(key,value):
    check(dict(event='beat',seq=1,health={key:value}))
for event in ('on','off','beat','unknown'):
    for seq in (0,10**9,10**9+1,None,False,1.0):
        check(dict(event=event,seq=seq))
for key,(low,high) in status._INT.items():
    for value in (low-1,low,high,high+1,None,True):
        health(key,value)
        if key in status._NET: check(dict(event="on",seq=1,health={key:value}))
for key,limit in status._STR.items():
    for value in ('я'*limit,'я'*(limit+1),None):
        health(key,value)
for key in status._BOOL:
    for value in (True,False,0):
        health(key,value)
for group in (*status.API_GROUPS,'extra'):
    for result in ({'ok':True},{'ok':False,'code':'timeout','age_s':3,'ms':70},{'ok':True,'ms':-1},{'ok':None},{'ok':True,'extra':0}):
        health('api',{group:result})
print(json.dumps(cases))`)
	raw, err := cmd.Output()
	if err != nil {
		t.Fatal(err)
	}
	var cases [][2]json.RawMessage
	if err = json.Unmarshal(raw, &cases); err != nil {
		t.Fatal(err)
	}
	for _, pair := range cases {
		got, err := json.Marshal(parseReport(pair[0]))
		var expected object
		if err != nil || json.Unmarshal(pair[1], &expected) != nil {
			t.Fatal("invalid fixture")
		}
		want, _ := json.Marshal(expected)
		if string(got) != string(want) {
			t.Errorf("%s: got %s, want %s", pair[0], got, want)
		}
	}
	t.Logf("%d fixtures", len(cases))
}
