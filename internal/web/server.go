package web

import (
	"bufio"
	"compress/gzip"
	"context"
	"crypto/sha256"
	"crypto/subtle"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"mime"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"
	"unicode/utf8"

	"github.com/mico-v/wxxyshall-monitoring/internal/auth"
	"github.com/mico-v/wxxyshall-monitoring/internal/charge"
	"github.com/mico-v/wxxyshall-monitoring/internal/collector"
	"github.com/mico-v/wxxyshall-monitoring/internal/config"
	"github.com/mico-v/wxxyshall-monitoring/internal/db"
	"github.com/mico-v/wxxyshall-monitoring/internal/schoollogin"
)

const (
	maxJSONBody = 1 << 20

	// readingsPerMinuteLimit / readingsBurstLimit: 公开数据接口（/api/readings、
	// /api/daily、/api/recharges、/api/power）共用的每 IP 限流。
	// 一个宿舍页正常浏览＝读数+功率 2 个请求，切筛选再各 1 个；考虑到宿舍区
	// 多人可能共用同一 NAT 出口 IP，这里给出较宽松的 120 次/分钟、突发 30，
	// 既避免正常浏览被误伤，又能限制单个 IP 的数据库查询速率。
	readingsPerMinuteLimit = 120
	readingsBurstLimit     = 30

	// maxConcurrentReadings: /api/readings 的全局并发上限。
	// SQLite 连接池只有 3 个连接，突发查询全部涌入会造成羊群效应：大量慢查询
	// 排队互拖，连带拖慢仪表盘其它请求。限为 4 个并发并快速失败，保证每次查询
	// 按自然速度完成（正常浏览 1-3 并发永远碰不到 503）。
	maxConcurrentReadings = 4

	// readingsSemWait: 信号量排队等待时间，超时立即 503（不长期挂起请求）。
	readingsSemWait = 250 * time.Millisecond

	// healthCacheTTL: /api/health 的数据库探活结果缓存时间，
	// 避免公开的健康检查接口反复占用共享 SQLite 连接池。
	healthCacheTTL = 3 * time.Second

	// 公开写入和学校发现接口的滥用保护。公开添加入口允许访客使用，
	// 但必须限制单 IP 频率、全局上游并发和目标总量，避免小水管被拖垮。
	publicAddPerMinuteLimit    = 6
	publicAddBurstLimit        = 3
	discoveryPerMinuteLimit    = 60
	discoveryBurstLimit        = 20
	adminVerifyPerMinuteLimit  = 20
	adminVerifyBurstLimit      = 5
	schoolLoginPerMinuteLimit  = 6
	schoolLoginBurstLimit      = 3
	userLoginPerMinuteLimit    = 12
	userLoginBurstLimit        = 6
	userReadPerMinuteLimit     = 120
	userReadBurstLimit         = 30
	userPaymentPerMinuteLimit  = 8
	userPaymentBurstLimit      = 3
	maxConcurrentDiscovery     = 4
	maxPublicTargets           = 200
	maxPublicTargetLabelLength = 80
	maxUserRechargeAmount      = 500
	minUserRechargeAmount      = 1
)

var errDiscoveryTokenMissing = errors.New("discovery token missing")
var errPublicTargetExists = errors.New("public target already exists")
var errPublicTargetLimit = errors.New("public target limit reached")

// Server 是 HTTP 服务器的主结构体。
type Server struct {
	cfgHub             *config.Hub
	database           *db.DB
	collector          *collector.Service
	schoolLogin        *schoollogin.Client
	discovery          *discoveryCache
	hub                *SSEHub
	jobMgr             *JobManager
	adminKey           string
	rootDir            string
	ctx                context.Context
	cancel             context.CancelFunc
	readingsLimiter    *ipLimiter    // 公开 /api/readings 的每 IP 限流
	readingsSem        chan struct{} // 公开 /api/readings 的全局并发信号量
	publicAddLimiter   *ipLimiter
	discoveryLimiter   *ipLimiter
	adminVerifyLimiter *ipLimiter
	schoolLoginLimiter *ipLimiter
	userLoginLimiter   *ipLimiter
	userReadLimiter    *ipLimiter
	userPaymentLimiter *ipLimiter
	rateLogLimiter     *ipLimiter
	discoverySem       chan struct{}
	health             healthTTL // 健康检查结果缓存
	userPortalMu       sync.Mutex
	userLoginSessions  map[string]*userLoginSession
	userChargeClients  map[string]*userChargeClient
	userPaymentOrders  map[string]*userPaymentOrder
}

type webhookConfigPatch struct {
	Enabled             *bool           `json:"enabled"`
	URL                 *string         `json:"url"`
	Token               *string         `json:"token"`
	TokenConfigured     *bool           `json:"token_configured"` // response-only marker; ignored on update
	NotifyMode          *string         `json:"notify_mode"`
	LowBalanceThreshold *float64        `json:"low_balance_threshold"`
	Body                *map[string]any `json:"body"`
}

// NewServer 创建一个新的 HTTP 服务器。
func NewServer(hub *config.Hub, dbPath, adminKey, rootDir string) (*Server, error) {
	database, err := db.Open(dbPath)
	if err != nil {
		return nil, fmt.Errorf("打开数据库失败: %w", err)
	}

	// 回填旧数据
	if err := database.BackfillRoomIDs(hub.Config()); err != nil {
		slog.Warn("回填宿舍 ID 失败", "err", err)
	}

	sseHub := NewSSEHub()
	serverCtx, cancel := context.WithCancel(context.Background())

	s := &Server{
		cfgHub:             hub,
		database:           database,
		collector:          collector.New(hub, database),
		schoolLogin:        schoollogin.NewClient(),
		discovery:          newDiscoveryCache(maxDiscoveryCacheEntries),
		hub:                sseHub,
		jobMgr:             NewJobManager(),
		adminKey:           adminKey,
		rootDir:            rootDir,
		ctx:                serverCtx,
		cancel:             cancel,
		readingsLimiter:    newIPLimiter(readingsPerMinuteLimit, readingsBurstLimit),
		readingsSem:        make(chan struct{}, maxConcurrentReadings),
		publicAddLimiter:   newIPLimiter(publicAddPerMinuteLimit, publicAddBurstLimit),
		discoveryLimiter:   newIPLimiter(discoveryPerMinuteLimit, discoveryBurstLimit),
		adminVerifyLimiter: newIPLimiter(adminVerifyPerMinuteLimit, adminVerifyBurstLimit),
		schoolLoginLimiter: newIPLimiter(schoolLoginPerMinuteLimit, schoolLoginBurstLimit),
		userLoginLimiter:   newIPLimiter(userLoginPerMinuteLimit, userLoginBurstLimit),
		userReadLimiter:    newIPLimiter(userReadPerMinuteLimit, userReadBurstLimit),
		userPaymentLimiter: newIPLimiter(userPaymentPerMinuteLimit, userPaymentBurstLimit),
		rateLogLimiter:     newIPLimiter(1, 1),
		discoverySem:       make(chan struct{}, maxConcurrentDiscovery),
		userLoginSessions:  make(map[string]*userLoginSession),
		userChargeClients:  make(map[string]*userChargeClient),
		userPaymentOrders:  make(map[string]*userPaymentOrder),
	}
	s.collector.SetReadingHandler(func(event collector.ReadingEvent) {
		if event.Target.IsShownInWeb() {
			s.hub.Broadcast("reading", readingEvent(event))
		}
	})

	return s, nil
}

// Handler 返回注册了所有路由的 http.Handler。
func (s *Server) Handler() http.Handler {
	mux := http.NewServeMux()

	// 前端页面
	mux.HandleFunc("GET /", s.handleRoot)
	mux.HandleFunc("GET /room/{campus}/{building}/{room}", s.handleRoom)
	mux.HandleFunc("GET /user", s.handleUserPortal)
	mux.HandleFunc("GET /user/{path...}", s.handleUserPortal)

	// API 路由
	mux.HandleFunc("GET /api/health", s.handleHealth)
	mux.HandleFunc("GET /api/events", s.handleSSE)
	mux.HandleFunc("GET /api/readings", s.limitReadings(s.handleReadings))
	mux.HandleFunc("GET /api/daily", s.limitReadings(s.handleDailyStats))
	mux.HandleFunc("GET /api/recharges", s.limitReadings(s.handleRechargeEvents))
	mux.HandleFunc("GET /api/power", s.limitReadings(s.handlePowerSeries))
	mux.HandleFunc("GET /api/config", s.handleGetConfig)
	// 单宿舍添加在 allow_public_add_target=true 时允许无密钥提交；
	// 其余配置写入始终要求管理密钥，由 handler 内部区分。
	mux.HandleFunc("POST /api/config", s.handleSaveConfig)
	mux.HandleFunc("POST /api/collect", s.requireAdmin(s.handleCollect))
	mux.HandleFunc("POST /api/collect-all", s.requireAdmin(s.handleCollectAll))
	mux.HandleFunc("GET /api/collect-all/status", s.requireAdmin(s.handleCollectStatus))
	mux.HandleFunc("POST /api/collect-all/cancel", s.requireAdmin(s.handleCollectCancel))
	mux.HandleFunc("GET /api/campuses", s.handleDiscover)
	mux.HandleFunc("GET /api/buildings", s.handleDiscover)
	mux.HandleFunc("GET /api/rooms", s.handleDiscover)
	mux.HandleFunc("POST /api/token", s.requireAdmin(s.handlePushToken))
	mux.HandleFunc("POST /api/school-login", s.requireAdmin(s.limitSchoolLogin(s.handleSchoolLogin)))
	mux.HandleFunc("POST /api/user/login/keyboard", s.limitUserLogin(s.handleUserLoginKeyboard))
	mux.HandleFunc("POST /api/user/login", s.limitUserLogin(s.handleUserLogin))
	mux.HandleFunc("GET /api/user/campuses", s.limitUserRead(s.handleUserCampuses))
	mux.HandleFunc("GET /api/user/buildings", s.limitUserRead(s.handleUserBuildings))
	mux.HandleFunc("GET /api/user/rooms", s.limitUserRead(s.handleUserRooms))
	mux.HandleFunc("GET /api/user/room", s.limitUserRead(s.handleUserRoom))
	mux.HandleFunc("GET /api/user/orders", s.limitUserRead(s.handleUserOrders))
	mux.HandleFunc("GET /api/user/card/overview", s.limitUserRead(s.handleUserCampusCardOverview))
	mux.HandleFunc("GET /api/user/card/transactions", s.limitUserRead(s.handleUserCampusCardTransactions))
	mux.HandleFunc("POST /api/user/recharge/order", s.limitUserPayment(s.handleUserCreateOrder))
	mux.HandleFunc("POST /api/user/recharge/prepare", s.limitUserPayment(s.handleUserPreparePayment))
	mux.HandleFunc("POST /api/user/recharge/pay", s.limitUserPayment(s.handleUserPay))
	mux.HandleFunc("POST /api/user/recharge/cancel", s.limitUserPayment(s.handleUserCancelOrder))
	// 密钥校验始终严格执行。
	mux.HandleFunc("POST /api/admin/verify", s.limitAdminVerify(s.requireAdminKey(s.handleAdminVerify)))

	// 静态文件
	mux.HandleFunc("GET /assets/", s.handleSPAAsset)
	mux.HandleFunc("GET /static/", s.handleStatic)
	mux.HandleFunc("GET /favicon.ico", s.serveFile("favicon.ico", "image/x-icon"))
	mux.HandleFunc("GET /sw.js", s.serveFile("sw.js", "application/javascript; charset=utf-8"))
	mux.HandleFunc("GET /manifest.json", s.serveFile("manifest.json", "application/manifest+json"))
	mux.HandleFunc("GET /offline.html", s.serveFile("offline.html", "text/html; charset=utf-8"))
	mux.HandleFunc("GET /404.html", s.serveFile("404.html", "text/html; charset=utf-8"))

	// 404 兜底
	mux.HandleFunc("/", s.handle404)

	return securityHeaders(gzipHandler(mux))
}

// ---- 前端页面 ----

func (s *Server) handleRoot(w http.ResponseWriter, r *http.Request) {
	if r.URL.Path != "/" {
		s.handle404(w, r)
		return
	}
	s.serveWebApp(w)
}

func (s *Server) handleRoom(w http.ResponseWriter, r *http.Request) {
	campus := r.PathValue("campus")
	building := r.PathValue("building")
	room := r.PathValue("room")

	// 验证该宿舍是否在监控列表中
	targets := s.cfgHub.Config().GetWebTargets()
	monitored := false
	for _, t := range targets {
		if t.Campus == campus && t.Building == building && t.Room == room {
			monitored = true
			break
		}
	}
	if !monitored {
		s.serve404(w)
		return
	}
	// 单宿舍页面始终公开加载。
	s.serveWebApp(w)
}

func (s *Server) handleUserPortal(w http.ResponseWriter, r *http.Request) {
	s.serveWebApp(w)
}

// ---- API 处理器 ----

func (s *Server) handleHealth(w http.ResponseWriter, r *http.Request) {
	now := time.Now()
	if healthy, fresh := s.health.get(now); fresh {
		s.writeHealth(w, healthy)
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), 2*time.Second)
	defer cancel()
	healthy := s.database.Ping(ctx) == nil
	s.health.set(now, healthy)
	s.writeHealth(w, healthy)
}

func (s *Server) writeHealth(w http.ResponseWriter, healthy bool) {
	body := map[string]any{"ok": healthy, "database": healthy, "version": appVersion()}
	if healthy {
		writeJSON(w, http.StatusOK, body)
		return
	}
	writeJSON(w, http.StatusServiceUnavailable, body)
}

// healthTTL 缓存最近一次数据库探活结果，防止公开的 /api/health 被频繁调用时
// 与读数查询/采集写入争抢共享的 SQLite 连接。
type healthTTL struct {
	mu      sync.Mutex
	updated time.Time
	healthy bool
}

func (h *healthTTL) get(now time.Time) (healthy, fresh bool) {
	h.mu.Lock()
	defer h.mu.Unlock()
	if now.Sub(h.updated) < healthCacheTTL {
		return h.healthy, true
	}
	return false, false
}

func (h *healthTTL) set(now time.Time, healthy bool) {
	h.mu.Lock()
	h.updated = now
	h.healthy = healthy
	h.mu.Unlock()
}

func (s *Server) handleSSE(w http.ResponseWriter, r *http.Request) {
	campus, building, room := r.URL.Query().Get("campus"), r.URL.Query().Get("building"), r.URL.Query().Get("room")
	if len(campus) > 128 || len(building) > 128 || len(room) > 128 {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "campus/building/room 参数过长"})
		return
	}
	roomScoped := campus != "" || building != "" || room != ""
	if roomScoped {
		if campus == "" || building == "" || room == "" {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "campus/building/room 必须同时提供"})
			return
		}
		visible := false
		for _, target := range s.cfgHub.Config().GetWebTargets() {
			if target.Campus == campus && target.Building == building && target.Room == room {
				visible = true
				break
			}
		}
		if !visible {
			writeJSON(w, http.StatusNotFound, map[string]string{"error": "宿舍不存在或未公开"})
			return
		}
	} else if !s.checkAdminKey(r) {
		w.Header().Set("WWW-Authenticate", `Bearer realm="elec-home"`)
		writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "聚合实时数据需要管理密钥"})
		return
	}
	flusher, ok := w.(http.Flusher)
	if !ok {
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "Streaming not supported"})
		return
	}

	w.Header().Set("Content-Type", "text/event-stream")
	w.Header().Set("Cache-Control", "no-cache")
	w.Header().Set("Connection", "keep-alive")
	w.Header().Set("X-Accel-Buffering", "no")
	ip := clientIP(r)
	id, ch, status := s.hub.Subscribe(ip)
	if status != subscribeOK {
		if status == subscribeIPLimited {
			// 单 IP 并发超限：明确 429 并要求稍后重连。
			w.Header().Set("Retry-After", "10")
			writeJSON(w, http.StatusTooManyRequests, map[string]string{"error": "当前 IP 的实时连接过多，请稍后重试"})
			return
		}
		w.Header().Set("Retry-After", "30")
		writeJSON(w, http.StatusServiceUnavailable, map[string]string{"error": "SSE 连接数已达上限或服务正在关闭"})
		return
	}
	defer s.hub.Unsubscribe(id, ip)
	controller := http.NewResponseController(w)
	writeEvent := func(data []byte) bool {
		_ = controller.SetWriteDeadline(time.Now().Add(10 * time.Second))
		_, err := w.Write(data)
		flusher.Flush()
		_ = controller.SetWriteDeadline(time.Time{})
		return err == nil
	}

	// 发送初始心跳
	if !writeEvent(MarshalHeartbeat()) {
		return
	}

	ticker := time.NewTicker(30 * time.Second)
	defer ticker.Stop()

	for {
		select {
		case evt, ok := <-ch:
			if !ok {
				// SSE Hub 已关闭（服务器优雅关闭）
				return
			}
			if roomScoped && evt.Event == "reading" {
				reading, ok := evt.Data.(ReadingEvent)
				if !ok || reading.Campus != campus || reading.Building != building || reading.Room != room {
					continue
				}
			}
			data, err := MarshalEvent(evt)
			if err != nil {
				continue
			}
			if !writeEvent(data) {
				return
			}
		case <-ticker.C:
			if !writeEvent(MarshalHeartbeat()) {
				return
			}
		case <-r.Context().Done():
			return
		}
	}
}

// parseRoomQuery 解析并校验 days 与 campus/building/room 过滤。
// 返回的 errMsg 非空时应以 400 响应。
func parseRoomQuery(r *http.Request) (days int, campus, building, room, errMsg string) {
	q := r.URL.Query()
	if d := q.Get("days"); d != "" {
		parsed, err := strconv.Atoi(d)
		if err != nil || parsed < 0 || parsed > 36500 {
			return 0, "", "", "", "days 必须是 0..36500 的整数"
		}
		days = parsed
	}
	campus, building, room = q.Get("campus"), q.Get("building"), q.Get("room")
	if len(campus) > 128 || len(building) > 128 || len(room) > 128 {
		return 0, "", "", "", "campus/building/room 参数过长"
	}
	filters := 0
	for _, value := range []string{campus, building, room} {
		if value != "" {
			filters++
		}
	}
	if filters != 0 && filters != 3 {
		return 0, "", "", "", "campus/building/room 必须同时提供"
	}
	return days, campus, building, room, ""
}

// requireAggregateAccess 校验聚合(无房间过滤)数据始终需要管理密钥。
// 返回 false 表示已写出响应。
func (s *Server) requireAggregateAccess(w http.ResponseWriter, r *http.Request, campus string) bool {
	if campus != "" {
		return true
	}
	if s.checkAdminKey(r) {
		return true
	}
	w.Header().Set("WWW-Authenticate", `Bearer realm="elec-home"`)
	writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "聚合数据需要管理密钥"})
	return false
}

// roomHidden 判断某宿舍是否被配置为不在网页展示。
func (s *Server) roomHidden(campus, building, room string) bool {
	key := campus + "|" + building + "|" + room
	for _, t := range s.cfgHub.Config().GetTargets() {
		if t.Key() == key && !t.IsShownInWeb() {
			return true
		}
	}
	return false
}

func (s *Server) handleReadings(w http.ResponseWriter, r *http.Request) {
	days, campus, building, room, errMsg := parseRoomQuery(r)
	if errMsg != "" {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": errMsg})
		return
	}
	if !s.requireAggregateAccess(w, r, campus) {
		return
	}

	rows, err := s.database.QueryReadings(days, campus, building, room)
	if err != nil {
		slog.Error("查询历史读数失败", "err", err)
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "查询失败"})
		return
	}

	// 解析 show_json 并添加 total_usage
	type outputRow struct {
		TS            string            `json:"ts"`
		Epoch         int64             `json:"epoch"`
		RoomLabel     string            `json:"room_label"`
		DisplayLabel  string            `json:"display_label"`
		SurplusCharge *float64          `json:"surplus_charge"`
		TotalUsage    *float64          `json:"total_usage"`
		Consumption   *float64          `json:"consumption_kwh"`
		Recharge      *float64          `json:"recharge_kwh"`
		Power         *float64          `json:"power_kw"`
		Show          map[string]string `json:"show"`
		Campus        string            `json:"campus"`
		Building      string            `json:"building"`
		Room          string            `json:"room"`
	}

	// 获取配置中的 label 映射
	targets := s.cfgHub.Config().GetWebTargets()
	labelMap := make(map[string]string)
	for _, t := range targets {
		labelMap[t.Key()] = t.DisplayLabel()
	}
	hidden := make(map[string]struct{})
	for _, t := range s.cfgHub.Config().GetTargets() {
		if !t.IsShownInWeb() {
			hidden[t.Key()] = struct{}{}
		}
	}
	// 聚合主页（无宿舍过滤）只展示当前配置的公开宿舍：已从 config 移除的
	// 历史房间不在配置里，也就没有稳定的排序位置，不应再滞留在主页。
	aggregate := campus == "" && building == "" && room == ""

	out := make([]outputRow, 0, len(rows))
	for _, row := range rows {
		key := row.Campus + "|" + row.Building + "|" + row.Room
		if _, ok := hidden[key]; ok {
			continue
		}
		label, visible := labelMap[key]
		if aggregate && !visible {
			continue
		}
		if !visible || label == "" {
			label = row.RoomLabel
		}

		out = append(out, outputRow{
			TS:            row.TS,
			Epoch:         row.Epoch,
			RoomLabel:     label,
			DisplayLabel:  label,
			SurplusCharge: row.SurplusCharge,
			TotalUsage:    row.TotalUsage,
			Consumption:   row.Consumption,
			Recharge:      row.Recharge,
			Power:         row.Power,
			Show:          row.Show,
			Campus:        row.Campus,
			Building:      row.Building,
			Room:          row.Room,
		})
	}

	writeJSON(w, http.StatusOK, out)
}

func (s *Server) handleDailyStats(w http.ResponseWriter, r *http.Request) {
	days, campus, building, room, errMsg := parseRoomQuery(r)
	if errMsg != "" {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": errMsg})
		return
	}
	if !s.requireAggregateAccess(w, r, campus) {
		return
	}
	if campus != "" && s.roomHidden(campus, building, room) {
		writeJSON(w, http.StatusOK, []db.DailyStat{})
		return
	}
	stats, err := s.database.QueryDailyStats(days, campus, building, room)
	if err != nil {
		slog.Error("查询每日统计失败", "err", err)
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "查询失败"})
		return
	}
	if stats == nil {
		stats = []db.DailyStat{}
	}
	writeJSON(w, http.StatusOK, stats)
}

func (s *Server) handleRechargeEvents(w http.ResponseWriter, r *http.Request) {
	days, campus, building, room, errMsg := parseRoomQuery(r)
	if errMsg != "" {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": errMsg})
		return
	}
	if !s.requireAggregateAccess(w, r, campus) {
		return
	}
	if campus != "" && s.roomHidden(campus, building, room) {
		writeJSON(w, http.StatusOK, []db.RechargeEvent{})
		return
	}
	events, err := s.database.QueryRechargeEvents(days, campus, building, room)
	if err != nil {
		slog.Error("查询充值记录失败", "err", err)
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "查询失败"})
		return
	}
	if events == nil {
		events = []db.RechargeEvent{}
	}
	writeJSON(w, http.StatusOK, events)
}

func (s *Server) handlePowerSeries(w http.ResponseWriter, r *http.Request) {
	days, campus, building, room, errMsg := parseRoomQuery(r)
	if errMsg != "" {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": errMsg})
		return
	}
	if !s.requireAggregateAccess(w, r, campus) {
		return
	}
	bucket := 60
	if b := r.URL.Query().Get("bucket"); b != "" {
		parsed, err := strconv.Atoi(b)
		if err != nil || parsed < 5 || parsed > 1440 {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "bucket 必须是 5..1440 的整数(分钟)"})
			return
		}
		bucket = parsed
	}
	if campus != "" && s.roomHidden(campus, building, room) {
		writeJSON(w, http.StatusOK, []db.PowerPoint{})
		return
	}
	points, err := s.database.QueryPowerSeries(days, campus, building, room, bucket)
	if err != nil {
		slog.Error("查询功率序列失败", "err", err)
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "查询失败"})
		return
	}
	if points == nil {
		points = []db.PowerPoint{}
	}
	writeJSON(w, http.StatusOK, points)
}

func (s *Server) handleGetConfig(w http.ResponseWriter, r *http.Request) {
	cfg := s.cfgHub.Config()
	keyAuthorized := s.checkAdminKey(r)
	if adminCredentialProvided(r) && !keyAuthorized {
		w.Header().Set("WWW-Authenticate", `Bearer realm="elec-admin"`)
		writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "管理密钥无效"})
		return
	}
	managementView := r.URL.Query().Get("admin") == "1"
	if managementView && !keyAuthorized {
		w.Header().Set("WWW-Authenticate", `Bearer realm="elec-admin"`)
		writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "管理密钥无效"})
		return
	}
	campus, building, room := r.URL.Query().Get("campus"), r.URL.Query().Get("building"), r.URL.Query().Get("room")
	if len(campus) > 128 || len(building) > 128 || len(room) > 128 {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "campus/building/room 参数过长"})
		return
	}
	roomFilters := 0
	for _, value := range []string{campus, building, room} {
		if value != "" {
			roomFilters++
		}
	}
	if roomFilters != 0 && roomFilters != 3 {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "campus/building/room 必须同时提供"})
		return
	}

	var publicTargets []config.Target
	if keyAuthorized {
		publicTargets = apiTargets(cfg.GetWebTargets(), false)
	}
	if roomFilters == 3 {
		for _, target := range cfg.GetWebTargets() {
			if target.Campus == campus && target.Building == building && target.Room == room {
				publicTargets = apiTargets([]config.Target{target}, false)
				break
			}
		}
	}
	out := map[string]any{
		"allow_public_add_target": cfg.IsPublicAddAllowed(),
		"targets":                 publicTargets,
		"defaults":                map[string]int{"feeitemid": config.DefaultFeeItemID, "appId": config.DefaultAppID},
	}
	if roomFilters == 3 && (cfg.IsPublicAddAllowed() || keyAuthorized) {
		exists, hidden := false, false
		key := campus + "|" + building + "|" + room
		for _, target := range cfg.GetTargets() {
			if target.Key() == key {
				if !keyAuthorized && !target.IsShownInWeb() {
					break
				}
				exists = true
				hidden = !target.IsShownInWeb()
				break
			}
		}
		out["target_exists"] = exists
		out["target_hidden"] = hidden
	}
	if managementView {
		out["targets"] = apiTargets(cfg.GetTargets(), true)
		out["username"] = cfg.Username
		out["port"] = cfg.Port
		out["base_url"] = cfg.BaseURL
		out["poll_interval_minutes"] = cfg.PollIntervalMin
		out["rate_limit_per_minute"] = cfg.RateLimitPerMinute
		out["allow_public_add_target"] = cfg.IsPublicAddAllowed()
		out["school_token"] = currentSchoolTokenStatus(s.cfgHub.Token())
		out["webhook"] = map[string]any{
			"enabled":               cfg.Webhook.Enabled,
			"url":                   cfg.Webhook.URL,
			"token_configured":      cfg.Webhook.Token != "",
			"notify_mode":           cfg.Webhook.NotifyMode,
			"low_balance_threshold": cfg.Webhook.LowBalanceThreshold,
			"body":                  cfg.Webhook.Body,
		}
		out["port_change_requires_restart"] = true
	}
	writeJSON(w, http.StatusOK, out)
}

func (s *Server) handleSaveConfig(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Username             *string             `json:"username"`
		AllowPublicAddTarget *bool               `json:"allow_public_add_target"`
		Port                 *int                `json:"port"`
		BaseURL              *string             `json:"base_url"`
		Targets              *[]config.Target    `json:"targets"`
		Target               *config.Target      `json:"target"`
		PollIntervalMin      *int                `json:"poll_interval_minutes"`
		RateLimitPerMinute   *int                `json:"rate_limit_per_minute"`
		Webhook              *webhookConfigPatch `json:"webhook"`
	}
	if err := decodeJSON(w, r, &body); err != nil {
		writeJSON(w, jsonDecodeStatus(err), map[string]string{"error": "JSON 解析失败: " + err.Error()})
		return
	}
	keyAuthorized := s.checkAdminKey(r)
	publicTargetOnly := body.Target != nil &&
		body.Username == nil && body.AllowPublicAddTarget == nil && body.Port == nil &&
		body.BaseURL == nil && body.Targets == nil && body.PollIntervalMin == nil &&
		body.RateLimitPerMinute == nil && body.Webhook == nil
	if !keyAuthorized && !(publicTargetOnly && s.cfgHub.Config().IsPublicAddAllowed()) {
		w.Header().Set("WWW-Authenticate", `Bearer realm="elec-admin"`)
		writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "需要管理密钥"})
		return
	}
	if !keyAuthorized {
		if !s.publicAddLimiter.Allow(clientIP(r)) {
			w.Header().Set("Retry-After", "10")
			writeJSON(w, http.StatusTooManyRequests, map[string]string{"error": "公开添加过于频繁，请稍后再试"})
			return
		}
		// 公开添加只允许选择宿舍身份和显示名，不允许访客写入通知、
		// webhook 或独立采集周期等管理字段。
		body.Target.FeeItemID = config.DefaultFeeItemID
		body.Target.AppID = config.DefaultAppID
		showInWeb := true
		body.Target.ShowInWeb = &showInWeb
		body.Target.PollIntervalMin = nil
		body.Target.NotifyMode = ""
		body.Target.NotifyTime = ""
		body.Target.Webhook = nil
		if utf8.RuneCountInString(strings.TrimSpace(body.Target.Label)) > maxPublicTargetLabelLength {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "宿舍显示名过长"})
			return
		}
	}
	if body.Port != nil && (*body.Port < 1024 || *body.Port > 65535) {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "port 必须在 1024..65535 之间"})
		return
	}
	if body.BaseURL != nil && strings.TrimSpace(*body.BaseURL) == "" {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "base_url 不能为空"})
		return
	}
	if body.PollIntervalMin != nil && (*body.PollIntervalMin < 1 || *body.PollIntervalMin > 7*24*60) {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "poll_interval_minutes 必须在 1..10080 之间"})
		return
	}
	if body.RateLimitPerMinute != nil && (*body.RateLimitPerMinute < 1 || *body.RateLimitPerMinute > 600) {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "rate_limit_per_minute 必须在 1..600 之间"})
		return
	}
	if body.Targets != nil {
		for i, target := range *body.Targets {
			if target.FeeItemID <= 0 || target.AppID <= 0 {
				writeJSON(w, http.StatusBadRequest, map[string]string{
					"error": fmt.Sprintf("targets[%d] 的 feeitemid/appId 必须为正整数", i),
				})
				return
			}
		}
	}
	if body.Target != nil {
		if body.Username != nil || body.AllowPublicAddTarget != nil || body.Port != nil || body.BaseURL != nil || body.Targets != nil ||
			body.PollIntervalMin != nil || body.RateLimitPerMinute != nil ||
			body.Webhook != nil {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "target 不能与其他配置字段同时提交"})
			return
		}
		body.Target.Campus = strings.TrimSpace(body.Target.Campus)
		body.Target.Building = strings.TrimSpace(body.Target.Building)
		body.Target.Room = strings.TrimSpace(body.Target.Room)
		body.Target.Label = strings.TrimSpace(body.Target.Label)
		if body.Target.Campus == "" || body.Target.Building == "" || body.Target.Room == "" {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "target 需要 campus/building/room"})
			return
		}
		if body.Target.FeeItemID == 0 {
			body.Target.FeeItemID = config.DefaultFeeItemID
		}
		if body.Target.AppID == 0 {
			body.Target.AppID = config.DefaultAppID
		}
		if body.Target.FeeItemID <= 0 || body.Target.AppID <= 0 {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "target 的 feeitemid/appId 必须为正整数"})
			return
		}
		if body.Target.PollIntervalMin != nil && (*body.Target.PollIntervalMin < 1 || *body.Target.PollIntervalMin > 7*24*60) {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "target 的 poll_interval_minutes 必须在 1..10080 之间"})
			return
		}
		if body.Target.Label == "" {
			body.Target.Label = body.Target.Campus + "/" + body.Target.Building + "/" + body.Target.Room
		}
	}
	oldPort := s.cfgHub.Config().Port
	cfg, err := s.cfgHub.UpdateConfig(func(cfg *config.Config) error {
		if body.Target != nil {
			target := *body.Target
			for i, old := range cfg.Targets {
				if old.Key() == target.Key() {
					if !keyAuthorized {
						return errPublicTargetExists
					}
					cfg.Targets[i].Label = target.Label
					if target.ShowInWeb != nil {
						cfg.Targets[i].ShowInWeb = target.ShowInWeb
					}
					if target.PollIntervalMin != nil {
						cfg.Targets[i].PollIntervalMin = target.PollIntervalMin
					}
					if target.NotifyMode != "" {
						cfg.Targets[i].NotifyMode = target.NotifyMode
					}
					if target.NotifyTime != "" {
						cfg.Targets[i].NotifyTime = target.NotifyTime
					}
					if target.Webhook != nil {
						webhook := *target.Webhook
						if webhook.Token == "" && old.Webhook != nil {
							webhook.Token = old.Webhook.Token
						}
						cfg.Targets[i].Webhook = &webhook
					}
					return nil
				}
			}
			if !keyAuthorized && len(cfg.Targets) >= maxPublicTargets {
				return errPublicTargetLimit
			}
			cfg.Targets = append(cfg.Targets, target)
			return nil
		}
		if body.Username != nil {
			cfg.Username = *body.Username
		}
		if body.AllowPublicAddTarget != nil {
			allowed := *body.AllowPublicAddTarget
			cfg.AllowPublicAddTarget = &allowed
		}
		if body.Port != nil {
			cfg.Port = *body.Port
		}
		if body.BaseURL != nil {
			cfg.BaseURL = *body.BaseURL
		}
		if body.Targets != nil {
			updatedTargets := append([]config.Target(nil), (*body.Targets)...)
			for i := range updatedTargets {
				if updatedTargets[i].Webhook == nil || updatedTargets[i].Webhook.Token != "" {
					continue
				}
				for _, old := range cfg.Targets {
					if old.Key() == updatedTargets[i].Key() && old.Webhook != nil {
						webhook := *updatedTargets[i].Webhook
						webhook.Token = old.Webhook.Token
						updatedTargets[i].Webhook = &webhook
						break
					}
				}
			}
			cfg.Targets = updatedTargets
		}
		if body.PollIntervalMin != nil {
			cfg.PollIntervalMin = *body.PollIntervalMin
		}
		if body.RateLimitPerMinute != nil {
			cfg.RateLimitPerMinute = *body.RateLimitPerMinute
		}
		if body.Webhook != nil {
			webhookCfg := cfg.Webhook
			if body.Webhook.Enabled != nil {
				webhookCfg.Enabled = *body.Webhook.Enabled
			}
			if body.Webhook.URL != nil {
				webhookCfg.URL = *body.Webhook.URL
			}
			if body.Webhook.Token != nil {
				webhookCfg.Token = *body.Webhook.Token
			}
			if body.Webhook.NotifyMode != nil {
				webhookCfg.NotifyMode = *body.Webhook.NotifyMode
			}
			if body.Webhook.LowBalanceThreshold != nil {
				webhookCfg.LowBalanceThreshold = *body.Webhook.LowBalanceThreshold
			}
			if body.Webhook.Body != nil {
				webhookCfg.Body = *body.Webhook.Body
			}
			cfg.Webhook = webhookCfg
		}
		return nil
	})
	if err != nil {
		if errors.Is(err, errPublicTargetExists) {
			writeJSON(w, http.StatusConflict, map[string]string{"error": "宿舍已存在，不能通过公开入口修改"})
			return
		}
		if errors.Is(err, errPublicTargetLimit) {
			w.Header().Set("Retry-After", "3600")
			writeJSON(w, http.StatusTooManyRequests, map[string]string{"error": "公开宿舍数量已达到上限"})
			return
		}
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "保存配置失败: " + err.Error()})
		return
	}
	s.collector.SetRate(cfg.RateLimitPerMinute)
	restartRequired := cfg.Port != oldPort
	slog.Info("配置已更新", "targets", len(cfg.Targets), "interval_minutes", cfg.PollIntervalMin, "rate_limit", cfg.RateLimitPerMinute, "restart_required", restartRequired)
	responseCfg := redactConfigForAPI(cfg)
	writeJSON(w, http.StatusOK, map[string]any{
		"ok": true, "config": responseCfg, "targets": apiTargets(cfg.GetTargets(), true),
		"restart_required": restartRequired,
	})
	if restartRequired {
		slog.Warn("端口配置已保存，需重启服务后生效", "old_port", oldPort, "new_port", cfg.Port)
	}
}

func apiTargets(targets []config.Target, includeWebhook bool) []config.Target {
	if len(targets) == 0 {
		return nil
	}
	result := append([]config.Target(nil), targets...)
	for i := range result {
		if result[i].Webhook == nil {
			continue
		}
		if !includeWebhook {
			result[i].Webhook = nil
			continue
		}
		webhook := *result[i].Webhook
		webhook.Token = ""
		result[i].Webhook = &webhook
	}
	return result
}

func redactConfigForAPI(cfg *config.Config) *config.Config {
	result := cfg.Clone()
	if result == nil {
		return nil
	}
	result.Webhook.Token = ""
	result.Targets = apiTargets(result.Targets, true)
	return result
}

func (s *Server) handleCollect(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Campus   string `json:"campus"`
		Building string `json:"building"`
		Room     string `json:"room"`
	}
	if err := decodeJSON(w, r, &body); err != nil {
		writeJSON(w, jsonDecodeStatus(err), map[string]string{"error": "请求体解析失败: " + err.Error()})
		return
	}

	tok := s.cfgHub.Token()
	cfg := s.cfgHub.Config()

	if tok == nil || tok.AccessToken == "" {
		writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "未登录，请先在「查询设置 → 学校账号」登录"})
		return
	}
	if auth.IsExpired(tok, 600) {
		writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "token 已过期或临近过期，请重新登录学校账号"})
		return
	}

	// 解析目标宿舍；空对象表示配置第一项，部分字段不允许静默回退。
	var target config.Target
	targets := cfg.GetTargets()
	fields := 0
	for _, value := range []string{body.Campus, body.Building, body.Room} {
		if value != "" {
			fields++
		}
	}
	if len(body.Campus) > 128 || len(body.Building) > 128 || len(body.Room) > 128 {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "campus/building/room 字段过长"})
		return
	}
	if fields != 0 && fields != 3 {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "campus/building/room 必须同时提供"})
		return
	}
	if fields == 3 {
		found := false
		for _, t := range targets {
			if t.Campus == body.Campus && t.Building == body.Building && t.Room == body.Room {
				target = t
				found = true
				break
			}
		}
		if !found {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "该宿舍不在监控列表中"})
			return
		}
	} else if len(targets) > 0 {
		target = targets[0]
	} else {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "还没有监控宿舍，请先在查询设置里添加"})
		return
	}

	result, err := s.collector.CollectOne(r.Context(), target)
	if errors.Is(err, collector.ErrBusy) {
		writeJSON(w, http.StatusConflict, map[string]string{"error": err.Error()})
		return
	}
	if err != nil {
		writeError(w, err)
		return
	}
	if result.Err != nil {
		writeError(w, result.Err)
		return
	}
	reading := result.Reading
	now := time.Now()

	writeJSON(w, http.StatusOK, map[string]any{
		"ok":             true,
		"room_label":     target.DisplayLabel(),
		"display_label":  target.DisplayLabel(),
		"campus":         target.Campus,
		"building":       target.Building,
		"room":           target.Room,
		"ts":             now.Format("2006-01-02 15:04:05"),
		"epoch":          now.Unix(),
		"surplus_charge": reading.SurplusCharge,
		"total_usage":    reading.TotalUsage(),
	})
}

func (s *Server) handleCollectAll(w http.ResponseWriter, r *http.Request) {
	tok := s.cfgHub.Token()
	cfg := s.cfgHub.Config()

	if tok == nil || tok.AccessToken == "" {
		writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "未登录，请先在「查询设置 → 学校账号」登录"})
		return
	}
	if auth.IsExpired(tok, 600) {
		writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "token 已过期或临近过期，请先重新登录"})
		return
	}

	targets := cfg.GetTargets()
	if len(targets) == 0 {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "还没有监控宿舍，请先在查询设置里添加"})
		return
	}
	if !s.collector.TryReserve() {
		writeJSON(w, http.StatusConflict, map[string]string{"error": collector.ErrBusy.Error()})
		return
	}

	job, jobCtx, ok := s.jobMgr.Start(s.ctx, len(targets))
	if !ok {
		s.collector.ReleaseReservation()
		writeJSON(w, http.StatusConflict, map[string]string{"error": "已有采集任务正在运行"})
		return
	}

	// 后台 goroutine 执行采集
	go s.runCollectJob(jobCtx, job.ID, targets)

	writeJSON(w, http.StatusAccepted, map[string]any{
		"ok":         true,
		"job_id":     job.ID,
		"state":      "queued",
		"requested":  len(targets),
		"status_url": fmt.Sprintf("/api/collect-all/status?job_id=%s", job.ID),
		"cancel_url": fmt.Sprintf("/api/collect-all/cancel?job_id=%s", job.ID),
	})
}

func (s *Server) handleCollectStatus(w http.ResponseWriter, r *http.Request) {
	jobID := r.URL.Query().Get("job_id")
	if jobID == "" || len(jobID) > 128 {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "job_id 参数缺失或过长"})
		return
	}

	job := s.jobMgr.Get(jobID)
	if job == nil {
		writeJSON(w, http.StatusNotFound, map[string]string{"error": "采集任务不存在或已过期"})
		return
	}
	if job.State == JobStateQueued || job.State == JobStateRunning || job.State == JobStateCancelling {
		job.Results = nil
	}

	writeJSON(w, http.StatusOK, job)
}

func (s *Server) handleCollectCancel(w http.ResponseWriter, r *http.Request) {
	jobID := r.URL.Query().Get("job_id")
	if jobID == "" || len(jobID) > 128 {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "job_id 参数缺失或过长"})
		return
	}
	if s.jobMgr.Cancel(jobID) {
		slog.Info("批量采集任务正在取消", "job_id", jobID)
		writeJSON(w, http.StatusAccepted, map[string]any{"ok": true, "state": "cancelling", "job_id": jobID})
	} else {
		writeJSON(w, http.StatusConflict, map[string]string{"error": "指定任务不是当前可取消的采集任务"})
	}
}

func (s *Server) handleDiscover(w http.ResponseWriter, r *http.Request) {
	cfg := s.cfgHub.Config()
	if cfg == nil {
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "配置不可用"})
		return
	}
	keyAuthorized := s.checkAdminKey(r)
	if !keyAuthorized {
		if !cfg.IsPublicAddAllowed() {
			w.Header().Set("WWW-Authenticate", `Bearer realm="elec-admin"`)
			writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "宿舍发现需要管理密钥"})
			return
		}
		if !s.discoveryLimiter.Allow(clientIP(r)) {
			w.Header().Set("Retry-After", "10")
			writeJSON(w, http.StatusTooManyRequests, map[string]string{"error": "宿舍查询过于频繁，请稍后再试"})
			return
		}
	}

	q := r.URL.Query()
	feeitemID := config.DefaultFeeItemID
	if fid := q.Get("feeitemid"); fid != "" {
		parsed, err := strconv.Atoi(fid)
		if err != nil || parsed <= 0 {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "feeitemid 必须为正整数"})
			return
		}
		feeitemID = parsed
	}
	appID := config.DefaultAppID
	if raw := q.Get("appId"); raw != "" {
		parsed, err := strconv.Atoi(raw)
		if err != nil || parsed <= 0 {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "appId 必须为正整数"})
			return
		}
		appID = parsed
	}
	if !keyAuthorized && (feeitemID != config.DefaultFeeItemID || appID != config.DefaultAppID) {
		writeJSON(w, http.StatusForbidden, map[string]string{"error": "公开查询只能使用默认电费项目"})
		return
	}

	var kind, campus, building string
	switch {
	case r.URL.Path == "/api/campuses":
		kind = "campuses"
	case r.URL.Path == "/api/buildings":
		kind = "buildings"
		campus = q.Get("campus")
		if campus == "" || len(campus) > 128 {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "campus 参数缺失或过长"})
			return
		}
	case r.URL.Path == "/api/rooms":
		kind = "rooms"
		campus = q.Get("campus")
		building = q.Get("building")
		if campus == "" || building == "" || len(campus) > 128 || len(building) > 128 {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "campus/building 参数缺失或过长"})
			return
		}
	default:
		writeJSON(w, http.StatusNotFound, map[string]string{"error": "not found"})
		return
	}

	key := discoveryCacheKey{
		baseURL: cfg.BaseURL, feeItemID: feeitemID, appID: appID,
		kind: kind, campus: campus, building: building,
	}
	select {
	case s.discoverySem <- struct{}{}:
		defer func() { <-s.discoverySem }()
	case <-time.After(250 * time.Millisecond):
		w.Header().Set("Retry-After", "2")
		writeJSON(w, http.StatusServiceUnavailable, map[string]string{"error": "宿舍查询繁忙，请稍后重试"})
		return
	case <-r.Context().Done():
		return
	}
	opts, cached, err := s.discovery.Get(r.Context(), key, func(ctx context.Context) ([]charge.Option, error) {
		tok := s.cfgHub.Token()
		if tok == nil || tok.AccessToken == "" {
			return nil, errDiscoveryTokenMissing
		}
		if auth.IsExpired(tok, 600) {
			return nil, &charge.ChargeAuthError{Msg: "token 已过期或临近过期，请重新登录学校账号"}
		}
		// 级联发现由 discoveryCache 在进程内缓存并合并相同并发请求，
		// 不占用定时/手动电费采集共用的 rate_limit_per_minute 节拍。
		client := charge.NewClient(cfg.BaseURL, tok.AccessToken)
		if err := client.EstablishContext(ctx, feeitemID, appID); err != nil {
			return nil, err
		}
		switch kind {
		case "campuses":
			return client.ListCampusesContext(ctx, feeitemID)
		case "buildings":
			return client.ListBuildingsContext(ctx, feeitemID, campus)
		default:
			return client.ListRoomsContext(ctx, feeitemID, campus, building)
		}
	})

	if err != nil {
		if errors.Is(err, errDiscoveryTokenMissing) {
			writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "未登录，请先在「查询设置 → 学校账号」登录"})
			return
		}
		writeError(w, err)
		return
	}

	if cached {
		w.Header().Set("X-Elec-Discovery-Cache", "hit")
	} else {
		w.Header().Set("X-Elec-Discovery-Cache", "miss")
	}
	writeJSON(w, http.StatusOK, opts)
}

type schoolTokenStatus struct {
	Configured  bool     `json:"configured"`
	Valid       bool     `json:"valid"`
	Expired     bool     `json:"expired"`
	Sno         string   `json:"sno,omitempty"`
	Source      string   `json:"source,omitempty"`
	LoginTime   int64    `json:"login_time,omitempty"`
	SecondsLeft *float64 `json:"seconds_left,omitempty"`
}

func currentSchoolTokenStatus(tok *config.Token) schoolTokenStatus {
	if tok == nil || strings.TrimSpace(tok.AccessToken) == "" {
		return schoolTokenStatus{}
	}
	expired := auth.IsExpired(tok, 600)
	return schoolTokenStatus{
		Configured:  true,
		Valid:       !expired,
		Expired:     expired,
		Sno:         tok.Sno,
		Source:      tok.Source,
		LoginTime:   tok.LoginTime,
		SecondsLeft: auth.SecondsLeft(tok),
	}
}

func (s *Server) handleSchoolLogin(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Username string `json:"username"`
		Password string `json:"password"`
	}
	if err := decodeJSON(w, r, &body); err != nil {
		writeJSON(w, jsonDecodeStatus(err), map[string]string{"error": "JSON 解析失败: " + err.Error()})
		return
	}
	body.Username = strings.TrimSpace(body.Username)
	if body.Username == "" || body.Password == "" {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "账号和密码不能为空"})
		return
	}
	if utf8.RuneCountInString(body.Username) > 128 || len(body.Password) > 256 {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "账号或密码过长"})
		return
	}

	cfg := s.cfgHub.Config()
	tok, err := s.schoolLogin.Login(r.Context(), cfg.BaseURL, body.Username, body.Password)
	if err != nil {
		switch {
		case errors.Is(err, schoollogin.ErrLoginChallenge):
			slog.Warn("学校账号登录需要额外验证", "err", err)
			writeJSON(w, http.StatusConflict, map[string]string{"error": err.Error()})
		case errors.Is(err, schoollogin.ErrCredentialsRejected), errors.Is(err, schoollogin.ErrLoginRejected):
			slog.Warn("学校账号登录被拒绝", "err", err)
			writeJSON(w, http.StatusUnauthorized, map[string]string{"error": err.Error()})
		default:
			slog.Warn("学校账号登录失败", "err", err)
			writeJSON(w, http.StatusBadGateway, map[string]string{"error": err.Error()})
		}
		return
	}
	if err := s.cfgHub.SetToken(tok); err != nil {
		slog.Error("保存学校登录 token 失败", "err", err)
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "保存 token 失败: " + err.Error()})
		return
	}
	if cfg.Username != body.Username {
		if _, err := s.cfgHub.UpdateConfig(func(cfg *config.Config) error {
			cfg.Username = body.Username
			return nil
		}); err != nil {
			slog.Warn("保存学校登录账号失败", "err", err)
		}
	}

	days := 0
	if tok.ExpiresIn > 0 {
		days = tok.ExpiresIn / 86400
	}
	slog.Info("学校账号登录成功", "expires_in_days", days)
	writeJSON(w, http.StatusOK, map[string]any{
		"ok":              true,
		"sno":             tok.Sno,
		"expires_in":      tok.ExpiresIn,
		"expires_in_days": days,
		"school_token":    currentSchoolTokenStatus(tok),
	})
}

func (s *Server) handlePushToken(w http.ResponseWriter, r *http.Request) {
	var tok config.Token
	if err := decodeJSON(w, r, &tok); err != nil {
		writeJSON(w, jsonDecodeStatus(err), map[string]string{"error": "JSON 解析失败: " + err.Error()})
		return
	}
	if tok.AccessToken == "" {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "缺少 access_token"})
		return
	}

	if tok.LoginTime == 0 {
		tok.LoginTime = time.Now().Unix()
	}
	if tok.Source == "" {
		tok.Source = "upload"
	}

	if err := s.cfgHub.SetToken(&tok); err != nil {
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "保存 token 失败: " + err.Error()})
		return
	}

	days := tok.ExpiresIn / 86400
	slog.Info("收到 token 推送", "expires_in_days", days)

	writeJSON(w, http.StatusOK, map[string]any{
		"ok":              true,
		"expires_in_days": days,
	})
}

func (s *Server) handleAdminVerify(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, map[string]bool{"ok": true})
}

// ---- 静态文件 ----

func (s *Server) handleStatic(w http.ResponseWriter, r *http.Request) {
	// 从嵌入的文件系统提供静态文件
	s.embeddedFileServer().ServeHTTP(w, r)
}

func (s *Server) serveFile(filename, ctype string) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		data, err := readEmbeddedFile(filename)
		if err != nil {
			// 回退到磁盘读取
			fullPath := filepath.Join(s.rootDir, filename)
			data, err = os.ReadFile(fullPath)
			if err != nil {
				s.handle404(w, r)
				return
			}
		}
		data = injectVersion(data)
		w.Header().Set("Content-Type", ctype)
		w.Header().Set("Content-Length", fmt.Sprintf("%d", len(data)))
		w.Header().Set("Cache-Control", "no-cache")
		w.Write(data)
	}
}

func (s *Server) serveWebApp(w http.ResponseWriter) {
	s.serveSPAIndex(w)
}

func (s *Server) handle404(w http.ResponseWriter, r *http.Request) {
	path := r.URL.Path
	if strings.HasPrefix(path, "/api/") || strings.HasPrefix(path, "/static/") {
		writeJSON(w, http.StatusNotFound, map[string]string{"error": "not found"})
		return
	}
	s.serve404(w)
}

// serve404 以 404 状态码输出 404 页面。
// 之前未知路径以 200 返回错误页，会让爬虫/缓存/扫描器把错误页当有效内容收录。
func (s *Server) serve404(w http.ResponseWriter) {
	data, err := readEmbeddedFile("404.html")
	if err != nil {
		writeJSON(w, http.StatusNotFound, map[string]string{"error": "not found"})
		return
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Content-Length", fmt.Sprintf("%d", len(data)))
	w.Header().Set("Cache-Control", "no-cache")
	w.WriteHeader(http.StatusNotFound)
	w.Write(data)
}

// ---- 中间件/辅助 ----

func (s *Server) limitAdminVerify(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !s.adminVerifyLimiter.Allow(clientIP(r)) {
			w.Header().Set("Retry-After", "10")
			writeJSON(w, http.StatusTooManyRequests, map[string]string{"error": "登录尝试过于频繁，请稍后再试"})
			return
		}
		next(w, r)
	}
}

func (s *Server) limitSchoolLogin(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !s.schoolLoginLimiter.Allow(clientIP(r)) {
			w.Header().Set("Retry-After", "20")
			writeJSON(w, http.StatusTooManyRequests, map[string]string{"error": "学校登录尝试过于频繁，请稍后再试"})
			return
		}
		next(w, r)
	}
}

func (s *Server) requireAdmin(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !s.checkAdminKey(r) {
			w.Header().Set("WWW-Authenticate", `Bearer realm="elec-admin"`)
			writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "管理密钥无效"})
			return
		}
		next(w, r)
	}
}

func (s *Server) requireAdminKey(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !s.checkAdminKey(r) {
			w.Header().Set("WWW-Authenticate", `Bearer realm="elec-admin"`)
			writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "管理密钥无效"})
			return
		}
		next(w, r)
	}
}

// limitReadings 保护公开 /api/readings：
// 1) 每 IP 令牌桶限流，限制单个来源的持续滥用速率；
// 2) 全局重查询信号量快速失败，防止突发查询堆满共享 SQLite 连接池造成羊群效应。
// 正常仪表盘使用（1-3 个并发）永远不会触发 503；超限返回 429/503 与 Retry-After。
func (s *Server) limitReadings(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		ip := clientIP(r)
		if s.readingsLimiter != nil && !s.readingsLimiter.Allow(ip) {
			// 每个来源最多每分钟记录一次，避免攻击流量把 journal 刷满。
			if s.rateLogLimiter.Allow(ip) {
				slog.Warn("公开数据接口限流", "ip", ip, "path", r.URL.Path)
			}
			w.Header().Set("Retry-After", "5")
			writeJSON(w, http.StatusTooManyRequests, map[string]string{"error": "请求过于频繁，请稍后再试"})
			return
		}
		select {
		case s.readingsSem <- struct{}{}:
			defer func() { <-s.readingsSem }()
			next(w, r)
		case <-time.After(readingsSemWait):
			// 信号量满：立即失败而不是排队，避免慢查询堆积拖垮整个连接池。
			w.Header().Set("Retry-After", "2")
			writeJSON(w, http.StatusServiceUnavailable, map[string]string{"error": "服务器繁忙，请稍后重试"})
		case <-r.Context().Done():
		}
	}
}

func (s *Server) checkAdminKey(r *http.Request) bool {
	if s.adminKey == "" {
		return false
	}
	authHeader := r.Header.Get("Authorization")
	provided := ""
	if strings.HasPrefix(strings.ToLower(authHeader), "bearer ") {
		provided = strings.TrimSpace(authHeader[7:])
	} else {
		provided = strings.TrimSpace(r.URL.Query().Get("key"))
	}
	if len(provided) < 16 || len(provided) > 256 {
		return false
	}
	providedHash := sha256.Sum256([]byte(provided))
	expectedHash := sha256.Sum256([]byte(s.adminKey))
	return subtle.ConstantTimeCompare(providedHash[:], expectedHash[:]) == 1
}

func adminCredentialProvided(r *http.Request) bool {
	return r.Header.Get("Authorization") != "" || r.URL.Query().Has("key")
}

// CloseSSE 关闭 SSE Hub，断开所有 SSE 客户端连接。
// 在服务器优雅关闭时调用，确保 Shutdown 不会因 SSE 长连接而超时。
func (s *Server) CloseSSE() {
	s.hub.Close()
}

func (s *Server) Close() error {
	s.cancel()
	s.jobMgr.CancelActive()
	s.CloseSSE()
	waitCtx, waitCancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer waitCancel()
	waitErr := errors.Join(s.jobMgr.Wait(waitCtx), s.collector.WaitIdle(waitCtx))
	notifyErr := s.collector.Close(waitCtx)
	if waitErr != nil {
		return errors.Join(waitErr, notifyErr)
	}
	return errors.Join(notifyErr, s.database.Close())
}

func (s *Server) Collector() *collector.Service { return s.collector }

// ---- 批量采集任务 ----

func (s *Server) runCollectJob(ctx context.Context, jobID string, targets []config.Target) {
	defer s.jobMgr.FinishActive(jobID)
	s.jobMgr.Update(jobID, func(job *CollectJob) {
		if job.State == JobStateQueued {
			job.State = JobStateRunning
		}
	})

	success, failed := 0, 0
	results := make([]JobResult, 0, len(targets))
	_, err := s.collector.CollectAllReserved(ctx, targets, func(progress collector.Progress) {
		t := progress.Result.Target
		if progress.Started {
			s.jobMgr.Update(jobID, func(job *CollectJob) {
				if job.State == JobStateCancelling || job.State == JobStateCancelled {
					return
				}
				job.Current = &JobCurrent{Campus: t.Campus, Building: t.Building, Room: t.Room, Label: t.DisplayLabel()}
			})
			return
		}
		jr := JobResult{
			RoomLabel: t.DisplayLabel(), DisplayLabel: t.DisplayLabel(),
			Campus: t.Campus, Building: t.Building, Room: t.Room,
		}
		if progress.Result.Err != nil {
			failed++
			jr.Error = progress.Result.Err.Error()
		} else {
			success++
			jr.SurplusCharge = progress.Result.Reading.SurplusCharge
			jr.TotalUsage = progress.Result.Reading.TotalUsage()
		}
		results = append(results, jr)
		completed := progress.Completed
		s.jobMgr.Update(jobID, func(job *CollectJob) {
			if job.State == JobStateCancelling || job.State == JobStateCancelled {
				return
			}
			job.Completed = completed
			job.Success = success
			job.Failed = failed
			job.Results = append(job.Results, jr)
			job.Current = nil
			job.Percent = completed * 100 / len(targets)
		})
	})
	if errors.Is(err, context.Canceled) || errors.Is(ctx.Err(), context.Canceled) {
		slog.Info("批量采集已取消", "completed", len(results))
		s.jobMgr.Update(jobID, func(job *CollectJob) {
			job.State = JobStateCancelled
			job.Current = nil
			job.Completed = len(results)
			job.Success = success
			job.Failed = failed
			job.Percent = len(results) * 100 / len(targets)
			job.Results = append([]JobResult(nil), results...)
		})
		return
	}
	if err != nil {
		slog.Warn("批量采集失败", "err", err)
		s.jobMgr.Update(jobID, func(job *CollectJob) {
			job.State = JobStateFailed
			job.Error = err.Error()
			job.Current = nil
			job.Completed = len(results)
			job.Success = success
			job.Failed = failed
			job.Percent = len(results) * 100 / len(targets)
			job.Results = append([]JobResult(nil), results...)
		})
		return
	}

	finalState := JobStateDone
	s.jobMgr.Update(jobID, func(job *CollectJob) {
		if job.State == JobStateCancelling || job.State == JobStateCancelled {
			finalState = JobStateCancelled
			job.State = JobStateCancelled
			job.Completed = len(results)
			job.Success = success
			job.Failed = failed
			job.Percent = len(results) * 100 / len(targets)
			job.Results = append([]JobResult(nil), results...)
			job.Current = nil
			return
		}
		job.State = JobStateDone
		job.Success = success
		job.Failed = failed
		job.Results = append([]JobResult(nil), results...)
		job.Current = nil
		job.Percent = 100
	})
	if finalState == JobStateCancelled {
		slog.Info("批量采集已取消", "completed", len(results))
	} else {
		slog.Info("批量采集完成", "success", success, "failed", failed)
	}
}

// ---- 工具函数 ----

// gzipHandler 包装 HTTP 处理器，对支持 gzip 的客户端压缩响应。
func gzipHandler(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Add("Vary", "Accept-Encoding")
		if r.Method == http.MethodHead || !acceptsEncoding(r.Header.Get("Accept-Encoding"), "gzip") {
			next.ServeHTTP(w, r)
			return
		}
		// SSE 不压缩
		if r.URL.Path == "/api/events" || strings.Contains(r.Header.Get("Accept"), "text/event-stream") {
			next.ServeHTTP(w, r)
			return
		}
		gw := &gzipResponseWriter{ResponseWriter: w}
		defer func() {
			if err := gw.Close(); err != nil {
				slog.Debug("关闭 gzip 响应失败", "err", err)
			}
		}()
		next.ServeHTTP(gw, r)
	})
}

type gzipResponseWriter struct {
	http.ResponseWriter
	Writer      *gzip.Writer
	wroteHeader bool
	compress    bool
}

func (w *gzipResponseWriter) WriteHeader(status int) {
	if w.wroteHeader {
		return
	}
	w.wroteHeader = true
	w.compress = statusAllowsBody(status) && w.Header().Get("Content-Encoding") == "" &&
		compressibleContentType(w.Header().Get("Content-Type"))
	if w.compress {
		w.Header().Del("Content-Length")
		w.Header().Set("Content-Encoding", "gzip")
		w.Writer = gzip.NewWriter(w.ResponseWriter)
	}
	w.ResponseWriter.WriteHeader(status)
}

func (w *gzipResponseWriter) Write(b []byte) (int, error) {
	if !w.wroteHeader {
		w.WriteHeader(http.StatusOK)
	}
	if !w.compress {
		return w.ResponseWriter.Write(b)
	}
	return w.Writer.Write(b)
}

func (w *gzipResponseWriter) Flush() {
	if !w.wroteHeader {
		w.WriteHeader(http.StatusOK)
	}
	if w.Writer != nil {
		_ = w.Writer.Flush()
	}
	if flusher, ok := w.ResponseWriter.(http.Flusher); ok {
		flusher.Flush()
	}
}

func (w *gzipResponseWriter) Close() error {
	if w.Writer == nil {
		return nil
	}
	return w.Writer.Close()
}

func (w *gzipResponseWriter) Unwrap() http.ResponseWriter { return w.ResponseWriter }

func (w *gzipResponseWriter) Hijack() (net.Conn, *bufio.ReadWriter, error) {
	hijacker, ok := w.ResponseWriter.(http.Hijacker)
	if !ok {
		return nil, nil, fmt.Errorf("底层 ResponseWriter 不支持 Hijack")
	}
	return hijacker.Hijack()
}

func securityHeaders(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Has("key") {
			w.Header().Set("Cache-Control", "no-store")
			w.Header().Set("Pragma", "no-cache")
		}
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("X-Frame-Options", "DENY")
		w.Header().Set("X-Permitted-Cross-Domain-Policies", "none")
		w.Header().Set("Referrer-Policy", "no-referrer")
		w.Header().Set("Cross-Origin-Opener-Policy", "same-origin")
		w.Header().Set("Cross-Origin-Resource-Policy", "same-origin")
		w.Header().Set("Permissions-Policy", "camera=(), microphone=(), geolocation=()")
		w.Header().Set("Content-Security-Policy", "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; worker-src 'self'; manifest-src 'self'; object-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")
		// 直接 TLS 或经 Caddy 等反代终止 TLS（X-Forwarded-Proto: https，反代会覆写该头）时
		// 启用 HSTS。纯 HTTP 响应中浏览器会忽略该头，不会误伤直连的明文部署。
		if r.TLS != nil || strings.EqualFold(r.Header.Get("X-Forwarded-Proto"), "https") {
			w.Header().Set("Strict-Transport-Security", "max-age=31536000")
		}
		next.ServeHTTP(w, r)
	})
}

func acceptsEncoding(header, encoding string) bool {
	var wildcard *float64
	for _, part := range strings.Split(header, ",") {
		segments := strings.Split(part, ";")
		name := strings.ToLower(strings.TrimSpace(segments[0]))
		if name != encoding && name != "*" {
			continue
		}
		quality := 1.0
		for _, parameter := range segments[1:] {
			key, value, found := strings.Cut(strings.TrimSpace(parameter), "=")
			if !found || !strings.EqualFold(strings.TrimSpace(key), "q") {
				continue
			}
			parsed, err := strconv.ParseFloat(strings.TrimSpace(value), 64)
			if err != nil {
				quality = 0
			} else {
				quality = parsed
			}
		}
		if name == encoding {
			return quality > 0
		}
		q := quality
		wildcard = &q
	}
	return wildcard != nil && *wildcard > 0
}

func statusAllowsBody(status int) bool {
	return status >= 200 && status != http.StatusNoContent && status != http.StatusResetContent && status != http.StatusNotModified
}

func compressibleContentType(contentType string) bool {
	mediaType := strings.ToLower(strings.TrimSpace(strings.SplitN(contentType, ";", 2)[0]))
	if mediaType == "" || mediaType == "image/svg+xml" {
		return true
	}
	if strings.HasPrefix(mediaType, "image/") || strings.HasPrefix(mediaType, "audio/") ||
		strings.HasPrefix(mediaType, "video/") || strings.HasPrefix(mediaType, "font/") {
		return false
	}
	switch mediaType {
	case "application/gzip", "application/zip", "application/pdf", "application/octet-stream":
		return false
	default:
		return true
	}
}

func decodeJSON(w http.ResponseWriter, r *http.Request, dst any) error {
	contentType := r.Header.Get("Content-Type")
	mediaType, _, err := mime.ParseMediaType(contentType)
	mediaType = strings.ToLower(mediaType)
	if err != nil || (mediaType != "application/json" && !strings.HasSuffix(mediaType, "+json")) {
		return fmt.Errorf("Content-Type 必须是 application/json")
	}
	r.Body = http.MaxBytesReader(w, r.Body, maxJSONBody)
	decoder := json.NewDecoder(r.Body)
	decoder.DisallowUnknownFields()
	if err := decoder.Decode(dst); err != nil {
		return err
	}
	var extra any
	if err := decoder.Decode(&extra); err != io.EOF {
		if err == nil {
			return fmt.Errorf("请求体只能包含一个 JSON 对象")
		}
		return err
	}
	return nil
}

func jsonDecodeStatus(err error) int {
	var maxBytesError *http.MaxBytesError
	if errors.As(err, &maxBytesError) {
		return http.StatusRequestEntityTooLarge
	}
	return http.StatusBadRequest
}

func readingEvent(event collector.ReadingEvent) ReadingEvent {
	reading := event.Reading
	out := ReadingEvent{
		TS: event.TS.Format("2006-01-02 15:04:05"), Epoch: event.TS.Unix(),
		Campus: event.Target.Campus, Building: event.Target.Building,
		Room: event.Target.Room, RoomLabel: event.Target.DisplayLabel(),
	}
	if reading != nil {
		out.SurplusCharge = reading.SurplusCharge
		out.TotalUsage = reading.TotalUsage()
	}
	return out
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(status)
	if err := json.NewEncoder(w).Encode(v); err != nil {
		// 客户端主动断开时写响应会报 broken pipe；这属于正常网络行为，
		// 降为 Debug 可避免攻击者通过大量断开连接刷 journal。
		slog.Debug("JSON 响应写入失败", "err", err)
	}
}

func writeError(w http.ResponseWriter, err error) {
	if err == nil {
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "服务器错误"})
		return
	}
	var authErr *charge.ChargeAuthError
	var chargeErr *charge.ChargeError
	switch {
	case errors.Is(err, context.Canceled):
		writeJSON(w, http.StatusRequestTimeout, map[string]string{"error": "请求已取消"})
	case errors.Is(err, collector.ErrBusy):
		writeJSON(w, http.StatusConflict, map[string]string{"error": collector.ErrBusy.Error()})
	case errors.As(err, &authErr):
		e := authErr
		writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "登录态失效: " + e.Error()})
	case errors.As(err, &chargeErr):
		e := chargeErr
		writeJSON(w, http.StatusBadGateway, map[string]string{"error": "学校接口异常: " + e.Error()})
	default:
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "服务器错误: " + err.Error()})
	}
}
