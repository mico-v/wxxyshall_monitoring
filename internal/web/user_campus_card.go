package web

import (
	"context"
	"errors"
	"net/http"
	"strconv"
	"strings"
	"time"

	"github.com/mico-v/wxxyshall-monitoring/internal/campuscard"
)

const maxUserCardPageSize = 50

type userCampusCardOverviewResponse struct {
	Month   string                      `json:"month"`
	Card    *campuscard.CardOverview    `json:"card"`
	Summary *campuscard.TurnoverSummary `json:"summary"`
}

func (s *Server) handleUserCampusCardOverview(w http.ResponseWriter, r *http.Request) {
	month, ok := userCampusCardMonth(w, r)
	if !ok {
		return
	}
	client, err := s.userCampusCardClient(r)
	if err != nil {
		s.writeUserCampusCardError(w, err)
		return
	}
	card, err := client.QueryCard(r.Context())
	if err != nil {
		s.writeUserCampusCardError(w, err)
		return
	}
	summary, err := client.QuerySummary(r.Context(), month)
	if err != nil {
		s.writeUserCampusCardError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, userCampusCardOverviewResponse{
		Month:   month,
		Card:    card,
		Summary: summary,
	})
}

func (s *Server) handleUserCampusCardTransactions(w http.ResponseWriter, r *http.Request) {
	month, ok := userCampusCardMonth(w, r)
	if !ok {
		return
	}
	current := 1
	if raw := strings.TrimSpace(r.URL.Query().Get("current")); raw != "" {
		parsed, err := strconv.Atoi(raw)
		if err != nil || parsed < 1 || parsed > 10_000 {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "current 必须是 1..10000 的整数"})
			return
		}
		current = parsed
	}
	size := 20
	if raw := strings.TrimSpace(r.URL.Query().Get("size")); raw != "" {
		parsed, err := strconv.Atoi(raw)
		if err != nil || parsed < 1 || parsed > maxUserCardPageSize {
			writeJSON(w, http.StatusBadRequest, map[string]string{
				"error": "size 必须是 1.." + strconv.Itoa(maxUserCardPageSize) + " 的整数",
			})
			return
		}
		size = parsed
	}
	client, err := s.userCampusCardClient(r)
	if err != nil {
		s.writeUserCampusCardError(w, err)
		return
	}
	page, err := client.ListTransactions(r.Context(), month, current, size)
	if err != nil {
		s.writeUserCampusCardError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, page)
}

func (s *Server) userCampusCardClient(r *http.Request) (*campuscard.Client, error) {
	token := strings.TrimSpace(r.Header.Get(userTokenHeader))
	if len(token) < 16 || len(token) > 64<<10 {
		return nil, &campuscard.AuthError{Msg: "学校登录状态无效，请重新登录"}
	}
	return campuscard.NewClient(s.cfgHub.Config().BaseURL, token), nil
}

func userCampusCardMonth(w http.ResponseWriter, r *http.Request) (string, bool) {
	month := strings.TrimSpace(r.URL.Query().Get("month"))
	if month == "" {
		month = time.Now().Format("2006-01")
	}
	if _, err := time.Parse("2006-01", month); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "month 必须是 YYYY-MM 格式"})
		return "", false
	}
	return month, true
}

func (s *Server) writeUserCampusCardError(w http.ResponseWriter, err error) {
	if err == nil {
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "服务器错误"})
		return
	}
	if campuscard.IsAuthError(err) {
		writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "学校登录已失效，请重新登录"})
		return
	}
	if errors.Is(err, context.Canceled) || errors.Is(err, context.DeadlineExceeded) {
		writeJSON(w, http.StatusRequestTimeout, map[string]string{"error": "校园卡请求已取消或超时"})
		return
	}
	writeJSON(w, http.StatusBadGateway, map[string]string{"error": err.Error()})
}
