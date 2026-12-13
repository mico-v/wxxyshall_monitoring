package campuscard

import (
	"context"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestClientQueriesSanitizedCardSummaryAndTransactions(t *testing.T) {
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if got := r.Header.Get("synjones-auth"); got != "bearer test-token" {
			t.Errorf("synjones-auth = %q", got)
		}
		if got := r.URL.Query().Get("synAccessSource"); got != "h5" {
			t.Errorf("synAccessSource = %q", got)
		}
		switch r.URL.Path {
		case "/berserker-app/ykt/tsm/queryCard":
			_, _ = w.Write([]byte(`{
				"code":200,
				"data":{
					"retcode":"0",
					"card":[{
						"cardname":"校园卡",
						"account":"12345678901234",
						"db_balance":6916,
						"unsettle_amount":-3970,
						"debitamt":-5,
						"lostflag":0,
						"freezeflag":0,
						"accinfo":[{"name":"电子账户","type":"9","balance":500}]
					}]
				}
			}`))
		case "/berserker-search/statistics/turnover/count":
			if got := r.URL.Query().Get("timeFrom"); got != "2026-12-01 00:00:00" {
				t.Errorf("count timeFrom = %q", got)
			}
			_, _ = w.Write([]byte(`{"code":200,"data":{"income":100,"expenses":2500}}`))
		case "/berserker-search/statistics/turnover/sum/user":
			_, _ = w.Write([]byte(`{"code":200,"data":{"2026-12-02":2000,"2026-12-01":500}}`))
		case "/berserker-search/statistics/turnover":
			_, _ = w.Write([]byte(`{"code":200,"data":[
				{"turnoverType":"二维码支付","amount":2400},
				{"turnoverType":"消费","amount":100}
			]}`))
		case "/berserker-search/search/personal/turnover":
			if got := r.URL.Query().Get("current"); got != "2" {
				t.Errorf("transaction current = %q", got)
			}
			_, _ = w.Write([]byte(`{"code":200,"data":{
				"current":2,"size":20,"pages":3,"total":41,
				"records":[
					{"effectdateStr":"2026-12-13 12:00:00","tranamt":1250,"typeFrom":2,"consumeTypeName":"餐饮","resume":"测试食堂","remark":"must-not-expose"},
					{"effectdateStr":"2026-12-12 08:00:00","tranamt":10000,"typeFrom":1,"resume":"充值"}
				]
			}}`))
		default:
			http.NotFound(w, r)
		}
	}))
	defer upstream.Close()

	client := NewClient(upstream.URL, "test-token")
	card, err := client.QueryCard(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	if len(card.Cards) != 1 {
		t.Fatalf("cards = %+v", card.Cards)
	}
	if got := card.Cards[0].Account; got != "**********1234" {
		t.Fatalf("masked account = %q", got)
	}
	if got := card.Cards[0].Balance; got != 34.46 {
		t.Fatalf("balance = %v, want 34.46", got)
	}
	if card.Cards[0].DebtAmount != 0 {
		t.Fatalf("negative debit must not become debt: %+v", card.Cards[0])
	}

	summary, err := client.QuerySummary(context.Background(), "2026-12")
	if err != nil {
		t.Fatal(err)
	}
	if summary.Income != 1 || summary.Expenses != 25 {
		t.Fatalf("summary = %+v", summary)
	}
	if len(summary.Daily) != 2 || summary.Daily[0].Date != "2026-12-01" || summary.Daily[0].Amount != 5 {
		t.Fatalf("daily = %+v", summary.Daily)
	}
	if len(summary.Categories) != 2 || summary.Categories[0].Name != "二维码支付" {
		t.Fatalf("categories = %+v", summary.Categories)
	}

	page, err := client.ListTransactions(context.Background(), "2026-12", 2, 20)
	if err != nil {
		t.Fatal(err)
	}
	if page.Current != 2 || page.Pages != 3 || page.Total != 41 || len(page.Records) != 2 {
		t.Fatalf("page = %+v", page)
	}
	if page.Records[0].Direction != "expense" || page.Records[0].Amount != 12.5 ||
		page.Records[0].Type != "餐饮" {
		t.Fatalf("expense = %+v", page.Records[0])
	}
	if strings.Contains(page.Records[0].Merchant, "must-not-expose") {
		t.Fatal("transaction remark leaked into response")
	}
}

func TestClientDetectsAuthFailure(t *testing.T) {
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusUnauthorized)
	}))
	defer upstream.Close()
	_, err := NewClient(upstream.URL, "expired-token").QueryCard(context.Background())
	if !IsAuthError(err) {
		t.Fatalf("err = %v, want auth error", err)
	}
}

func TestMonthBoundsRejectsInvalidMonth(t *testing.T) {
	if _, _, err := monthBounds("2026-13"); err == nil {
		t.Fatal("invalid month should fail")
	}
}
