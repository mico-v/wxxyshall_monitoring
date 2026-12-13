// Package campuscard queries read-only campus card data from the school portal.
package campuscard

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"math"
	"net/http"
	"net/url"
	"sort"
	"strconv"
	"strings"
	"time"
)

const (
	maxResponseBody = 8 << 20
	userAgent       = "Mozilla/5.0 (Linux; Android 13; Pixel 5) AppleWebKit/537.36 " +
		"(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
)

var (
	// ErrAuth indicates that the school token is missing, expired, or rejected.
	ErrAuth = errors.New("学校登录已失效")
)

// AuthError describes a rejected campus card request.
type AuthError struct {
	Msg string
	Err error
}

func (e *AuthError) Error() string { return e.Msg }
func (e *AuthError) Unwrap() error { return e.Err }

// IsAuthError reports whether err represents an expired school session.
func IsAuthError(err error) bool {
	var target *AuthError
	return errors.As(err, &target)
}

// APIError describes an invalid or unsuccessful school portal response.
type APIError struct {
	Msg string
	Err error
}

func (e *APIError) Error() string { return e.Msg }
func (e *APIError) Unwrap() error { return e.Err }

// Client queries the read-only campus card services.
type Client struct {
	baseURL    string
	token      string
	httpClient *http.Client
}

// NewClient creates a campus card client using an existing school access token.
func NewClient(baseURL, token string) *Client {
	return &Client{
		baseURL: strings.TrimRight(strings.TrimSpace(baseURL), "/"),
		token:   strings.TrimSpace(token),
		httpClient: &http.Client{
			Timeout: 20 * time.Second,
			Transport: &http.Transport{
				MaxIdleConns:          4,
				MaxIdleConnsPerHost:   2,
				MaxConnsPerHost:       4,
				IdleConnTimeout:       30 * time.Second,
				TLSHandshakeTimeout:   10 * time.Second,
				ResponseHeaderTimeout: 15 * time.Second,
				ExpectContinueTimeout: time.Second,
			},
		},
	}
}

// CardAccount is one sub-account exposed by the card response.
type CardAccount struct {
	Name    string  `json:"name"`
	Type    string  `json:"type,omitempty"`
	Balance float64 `json:"balance"`
}

// CardBalance is a sanitized campus card balance snapshot.
type CardBalance struct {
	Name          string        `json:"name"`
	Account       string        `json:"account"`
	Balance       float64       `json:"balance"`
	CardBalance   float64       `json:"card_balance"`
	PendingAmount float64       `json:"pending_amount"`
	DebtAmount    float64       `json:"debt_amount,omitempty"`
	Lost          bool          `json:"lost"`
	Frozen        bool          `json:"frozen"`
	Accounts      []CardAccount `json:"accounts,omitempty"`
}

// CardOverview is the normalized response for all cards on the account.
type CardOverview struct {
	Cards        []CardBalance `json:"cards"`
	TotalBalance float64       `json:"total_balance"`
	TotalDebt    float64       `json:"total_debt,omitempty"`
}

// DailyAmount is a single point in the daily turnover series.
type DailyAmount struct {
	Date   string  `json:"date"`
	Amount float64 `json:"amount"`
}

// TurnoverCategory is one turnover category for the selected month.
type TurnoverCategory struct {
	Name   string  `json:"name"`
	Amount float64 `json:"amount"`
}

// TurnoverSummary is the monthly card income and spending summary.
type TurnoverSummary struct {
	Month      string             `json:"month"`
	Income     float64            `json:"income"`
	Expenses   float64            `json:"expenses"`
	Daily      []DailyAmount      `json:"daily"`
	Categories []TurnoverCategory `json:"categories"`
}

// Transaction is one sanitized card transaction.
type Transaction struct {
	Time      string  `json:"time"`
	Amount    float64 `json:"amount"`
	Direction string  `json:"direction"`
	Type      string  `json:"type"`
	Merchant  string  `json:"merchant"`
}

// TransactionPage is one page of sanitized card transactions.
type TransactionPage struct {
	Current int           `json:"current"`
	Size    int           `json:"size"`
	Pages   int           `json:"pages"`
	Total   int           `json:"total"`
	Records []Transaction `json:"records"`
}

// QueryCard returns the current user's campus card balances.
//
// The school currently uses ecard type 0, whose displayed balance is the card
// balance + unsettled amount + electronic-account balances.
func (c *Client) QueryCard(ctx context.Context) (*CardOverview, error) {
	body, err := c.getJSON(ctx, "/berserker-app/ykt/tsm/queryCard", nil)
	if err != nil {
		return nil, err
	}
	data := objectValue(body["data"])
	retcode := strings.TrimSpace(stringValue(data["retcode"]))
	if retcode != "" && retcode != "0" {
		message := strings.TrimSpace(stringValue(data["errmsg"]))
		if message == "" {
			message = "学校返回校园卡查询失败"
		}
		return nil, &APIError{Msg: message}
	}

	cards := make([]CardBalance, 0)
	for _, item := range arrayValue(data["card"]) {
		raw := objectValue(item)
		if len(raw) == 0 {
			continue
		}
		accountSumCents := 0.0
		accounts := make([]CardAccount, 0)
		for _, accountItem := range arrayValue(raw["accinfo"]) {
			accountRaw := objectValue(accountItem)
			if len(accountRaw) == 0 {
				continue
			}
			balanceCents := numberValue(accountRaw["balance"])
			accountSumCents += balanceCents
			accounts = append(accounts, CardAccount{
				Name:    strings.TrimSpace(stringValue(accountRaw["name"])),
				Type:    strings.TrimSpace(stringValue(accountRaw["type"])),
				Balance: centsToYuan(balanceCents),
			})
		}
		cardBalanceCents := numberValue(raw["db_balance"])
		pendingCents := numberValue(raw["unsettle_amount"])
		debtCents := math.Max(0, numberValue(raw["debitamt"]))
		name := strings.TrimSpace(stringValue(raw["cardname"]))
		if name == "" {
			name = "校园卡"
		}
		cards = append(cards, CardBalance{
			Name:          name,
			Account:       maskAccount(stringValue(raw["account"])),
			Balance:       centsToYuan(cardBalanceCents + pendingCents + accountSumCents),
			CardBalance:   centsToYuan(cardBalanceCents),
			PendingAmount: centsToYuan(pendingCents),
			DebtAmount:    centsToYuan(debtCents),
			Lost:          intValue(raw["lostflag"]) == 1,
			Frozen:        intValue(raw["freezeflag"]) == 1,
			Accounts:      accounts,
		})
	}

	var totalBalance, totalDebt float64
	for _, card := range cards {
		totalBalance += card.Balance
		totalDebt += card.DebtAmount
	}
	return &CardOverview{
		Cards:        cards,
		TotalBalance: roundYuan(totalBalance),
		TotalDebt:    roundYuan(totalDebt),
	}, nil
}

// QuerySummary returns monthly card totals, daily spending, and category totals.
func (c *Client) QuerySummary(ctx context.Context, month string) (*TurnoverSummary, error) {
	from, to, err := monthBounds(month)
	if err != nil {
		return nil, err
	}
	baseParams := url.Values{
		"timeFrom": {from},
		"timeTo":   {to},
	}

	countBody, err := c.getJSON(ctx, "/berserker-search/statistics/turnover/count", baseParams)
	if err != nil {
		return nil, err
	}
	countData := objectValue(countBody["data"])

	dailyParams := url.Values{
		"dateStr":           {month},
		"dateType":          {"month"},
		"statisticsDateStr": {"day"},
		"type":              {"2"},
	}
	dailyBody, err := c.getJSON(ctx, "/berserker-search/statistics/turnover/sum/user", dailyParams)
	if err != nil {
		return nil, err
	}
	dailyRaw := objectValue(dailyBody["data"])
	dailyKeys := make([]string, 0, len(dailyRaw))
	for day := range dailyRaw {
		dailyKeys = append(dailyKeys, day)
	}
	sort.Strings(dailyKeys)
	daily := make([]DailyAmount, 0, len(dailyKeys))
	for _, day := range dailyKeys {
		daily = append(daily, DailyAmount{
			Date:   day,
			Amount: centsToYuan(numberValue(dailyRaw[day])),
		})
	}

	categoryParams := url.Values{
		"type":     {"2"},
		"timeFrom": {from},
		"timeTo":   {to},
	}
	categoryBody, err := c.getJSON(ctx, "/berserker-search/statistics/turnover", categoryParams)
	if err != nil {
		return nil, err
	}
	categories := make([]TurnoverCategory, 0)
	for _, item := range arrayValue(categoryBody["data"]) {
		raw := objectValue(item)
		name := strings.TrimSpace(stringValue(raw["turnoverType"]))
		if name == "" {
			name = strings.TrimSpace(stringValue(raw["nameEn"]))
		}
		if name == "" {
			continue
		}
		categories = append(categories, TurnoverCategory{
			Name:   name,
			Amount: centsToYuan(numberValue(raw["amount"])),
		})
	}

	return &TurnoverSummary{
		Month:      month,
		Income:     centsToYuan(numberValue(countData["income"])),
		Expenses:   centsToYuan(numberValue(countData["expenses"])),
		Daily:      daily,
		Categories: categories,
	}, nil
}

// ListTransactions returns one page of card transactions for the selected month.
func (c *Client) ListTransactions(ctx context.Context, month string, current, size int) (*TransactionPage, error) {
	from, to, err := monthBounds(month)
	if err != nil {
		return nil, err
	}
	body, err := c.getJSON(ctx, "/berserker-search/search/personal/turnover", url.Values{
		"size":     {strconv.Itoa(size)},
		"current":  {strconv.Itoa(current)},
		"timeFrom": {from},
		"timeTo":   {to},
	})
	if err != nil {
		return nil, err
	}
	data := objectValue(body["data"])
	records := make([]Transaction, 0)
	for _, item := range arrayValue(data["records"]) {
		raw := objectValue(item)
		if len(raw) == 0 {
			continue
		}
		typeFrom := intValue(raw["typeFrom"])
		direction := "expense"
		typeLabel := "消费"
		if typeFrom == 1 {
			direction = "income"
			typeLabel = "收入"
		}
		switch intValue(raw["typeId"]) {
		case 1:
			typeLabel = "消费"
		case 4:
			typeLabel = "二维码支付"
		}
		if category := strings.TrimSpace(stringValue(raw["consumeTypeName"])); category != "" {
			typeLabel = category
		}
		when := strings.TrimSpace(stringValue(raw["effectdateStr"]))
		if when == "" {
			when = strings.TrimSpace(stringValue(raw["jndatetimeStr"]))
		}
		records = append(records, Transaction{
			Time:      when,
			Amount:    centsToYuan(numberValue(raw["tranamt"])),
			Direction: direction,
			Type:      typeLabel,
			Merchant:  strings.TrimSpace(stringValue(raw["resume"])),
		})
	}
	return &TransactionPage{
		Current: intValueDefault(data["current"], current),
		Size:    intValueDefault(data["size"], size),
		Pages:   intValueDefault(data["pages"], 0),
		Total:   intValueDefault(data["total"], len(records)),
		Records: records,
	}, nil
}

func (c *Client) getJSON(ctx context.Context, path string, params url.Values) (map[string]any, error) {
	if strings.TrimSpace(c.token) == "" {
		return nil, &AuthError{Msg: ErrAuth.Error(), Err: ErrAuth}
	}
	if ctx == nil {
		ctx = context.Background()
	}
	if params == nil {
		params = make(url.Values)
	}
	params.Set("synAccessSource", "h5")
	requestURL := c.baseURL + path
	if encoded := params.Encode(); encoded != "" {
		requestURL += "?" + encoded
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, requestURL, nil)
	if err != nil {
		return nil, &APIError{Msg: "创建校园卡请求失败", Err: err}
	}
	req.Header.Set("User-Agent", userAgent)
	req.Header.Set("Accept", "application/json, text/plain, */*")
	req.Header.Set("synjones-auth", "bearer "+c.token)
	req.Header.Set("synAccessSource", "h5")

	resp, err := c.httpClient.Do(req)
	if err != nil {
		if ctx.Err() != nil {
			return nil, &APIError{Msg: "校园卡请求已取消", Err: ctx.Err()}
		}
		return nil, &APIError{Msg: "校园卡服务网络错误", Err: err}
	}
	defer resp.Body.Close()
	if resp.StatusCode == http.StatusUnauthorized || resp.StatusCode == http.StatusForbidden {
		return nil, &AuthError{Msg: ErrAuth.Error()}
	}
	if resp.StatusCode < http.StatusOK || resp.StatusCode >= http.StatusMultipleChoices {
		return nil, &APIError{Msg: fmt.Sprintf("校园卡服务 HTTP %d", resp.StatusCode)}
	}

	decoder := json.NewDecoder(io.LimitReader(resp.Body, maxResponseBody+1))
	decoder.UseNumber()
	var body map[string]any
	if err := decoder.Decode(&body); err != nil {
		return nil, &APIError{Msg: "校园卡服务返回非 JSON 数据", Err: err}
	}
	code := intValue(body["code"])
	if code == http.StatusUnauthorized || code == http.StatusForbidden || code == 1001 {
		return nil, &AuthError{Msg: ErrAuth.Error()}
	}
	if code != http.StatusOK {
		message := strings.TrimSpace(stringValue(body["msg"]))
		if message == "" {
			message = fmt.Sprintf("校园卡服务返回异常 code=%d", code)
		}
		return nil, &APIError{Msg: message}
	}
	return body, nil
}

func monthBounds(month string) (string, string, error) {
	parsed, err := time.Parse("2006-01", strings.TrimSpace(month))
	if err != nil {
		return "", "", &APIError{Msg: "month 必须是 YYYY-MM 格式", Err: err}
	}
	from := time.Date(parsed.Year(), parsed.Month(), 1, 0, 0, 0, 0, time.Local)
	to := from.AddDate(0, 1, -1)
	return from.Format("2006-01-02 15:04:05"),
		to.Format("2006-01-02") + " 23:59:59", nil
}

func maskAccount(value string) string {
	value = strings.TrimSpace(value)
	runes := []rune(value)
	if len(runes) == 0 {
		return ""
	}
	if len(runes) <= 4 {
		return strings.Repeat("*", len(runes))
	}
	return strings.Repeat("*", len(runes)-4) + string(runes[len(runes)-4:])
}

func centsToYuan(value float64) float64 {
	if math.IsNaN(value) || math.IsInf(value, 0) {
		return 0
	}
	return roundYuan(value / 100)
}

func roundYuan(value float64) float64 {
	return math.Round(value*100) / 100
}

func objectValue(value any) map[string]any {
	result, _ := value.(map[string]any)
	return result
}

func arrayValue(value any) []any {
	result, _ := value.([]any)
	return result
}

func stringValue(value any) string {
	switch typed := value.(type) {
	case string:
		return typed
	case json.Number:
		return typed.String()
	case float64:
		return strconv.FormatFloat(typed, 'f', -1, 64)
	case nil:
		return ""
	default:
		return fmt.Sprintf("%v", typed)
	}
}

func numberValue(value any) float64 {
	switch typed := value.(type) {
	case json.Number:
		number, _ := typed.Float64()
		return number
	case float64:
		return typed
	case float32:
		return float64(typed)
	case int:
		return float64(typed)
	case int64:
		return float64(typed)
	case string:
		number, _ := strconv.ParseFloat(strings.TrimSpace(typed), 64)
		return number
	default:
		return 0
	}
}

func intValue(value any) int {
	return int(numberValue(value))
}

func intValueDefault(value any, fallback int) int {
	if value == nil {
		return fallback
	}
	return intValue(value)
}
