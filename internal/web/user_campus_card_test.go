package web

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/mico-v/wxxyshall-monitoring/internal/config"
)

func TestUserCampusCardRoutes(t *testing.T) {
	server := newTestServer(t)
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if got := r.Header.Get("synjones-auth"); got != "bearer frontier-token-123" {
			t.Errorf("synjones-auth = %q", got)
		}
		switch r.URL.Path {
		case "/berserker-app/ykt/tsm/queryCard":
			_, _ = w.Write([]byte(`{"code":200,"data":{"retcode":"0","card":[{
				"cardname":"校园卡","account":"998877665544","db_balance":1000,
				"unsettle_amount":0,"lostflag":0,"freezeflag":0,"accinfo":[]
			}]}}`))
		case "/berserker-search/statistics/turnover/count":
			_, _ = w.Write([]byte(`{"code":200,"data":{"income":0,"expenses":1000}}`))
		case "/berserker-search/statistics/turnover/sum/user":
			_, _ = w.Write([]byte(`{"code":200,"data":{"2026-12-01":1000}}`))
		case "/berserker-search/statistics/turnover":
			_, _ = w.Write([]byte(`{"code":200,"data":[{"turnoverType":"消费","amount":1000}]}`))
		case "/berserker-search/search/personal/turnover":
			_, _ = w.Write([]byte(`{"code":200,"data":{"current":1,"size":20,"pages":1,"total":1,"records":[{
				"effectdateStr":"2026-12-01 08:00:00","tranamt":1000,"typeFrom":2,
				"consumeTypeName":"消费","resume":"测试地点","remark":"hidden"
			}]}}`))
		default:
			http.NotFound(w, r)
		}
	}))
	defer upstream.Close()
	if _, err := server.cfgHub.UpdateConfig(func(cfg *config.Config) error {
		cfg.BaseURL = upstream.URL
		return nil
	}); err != nil {
		t.Fatal(err)
	}

	req := httptest.NewRequest(http.MethodGet, "/api/user/card/overview?month=2026-12", nil)
	req.Header.Set(userTokenHeader, "frontier-token-123")
	rec := httptest.NewRecorder()
	server.Handler().ServeHTTP(rec, req)
	if rec.Code != http.StatusOK {
		t.Fatalf("overview status = %d body=%s", rec.Code, rec.Body.String())
	}
	if strings.Contains(rec.Body.String(), "998877665544") {
		t.Fatal("overview leaked the full card account")
	}
	var overview struct {
		Card struct {
			TotalBalance float64 `json:"total_balance"`
		} `json:"card"`
		Summary struct {
			Expenses float64 `json:"expenses"`
		} `json:"summary"`
	}
	if err := json.Unmarshal(rec.Body.Bytes(), &overview); err != nil {
		t.Fatal(err)
	}
	if overview.Card.TotalBalance != 10 || overview.Summary.Expenses != 10 {
		t.Fatalf("unexpected overview: %s", rec.Body.String())
	}

	req = httptest.NewRequest(
		http.MethodGet,
		"/api/user/card/transactions?month=2026-12&current=1&size=20",
		nil,
	)
	req.Header.Set(userTokenHeader, "frontier-token-123")
	rec = httptest.NewRecorder()
	server.Handler().ServeHTTP(rec, req)
	if rec.Code != http.StatusOK {
		t.Fatalf("transactions status = %d body=%s", rec.Code, rec.Body.String())
	}
	if strings.Contains(rec.Body.String(), "hidden") {
		t.Fatal("transactions leaked raw remark")
	}
}

func TestUserCampusCardRejectsMissingToken(t *testing.T) {
	server := newTestServer(t)
	rec := httptest.NewRecorder()
	server.Handler().ServeHTTP(
		rec,
		httptest.NewRequest(http.MethodGet, "/api/user/card/overview?month=2026-12", nil),
	)
	if rec.Code != http.StatusUnauthorized {
		t.Fatalf("status = %d body=%s, want 401", rec.Code, rec.Body.String())
	}
}
