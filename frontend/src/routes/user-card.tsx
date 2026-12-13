import * as React from 'react';
import { createRoute, Link } from '@tanstack/react-router';
import { useQueryClient } from '@tanstack/react-query';
import {
  IconArrowLeft,
  IconChartBar,
  IconChevronLeft,
  IconChevronRight,
  IconCreditCard,
  IconRefresh,
  IconTrendingDown,
  IconTrendingUp,
  IconWallet,
} from '@tabler/icons-react';
import { TimeSeriesChart, type SeriesPoint } from '@/components/charts/time-series-chart';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table';
import { PAGE_CONTAINER_CLASSES, PALETTE } from '@/lib/constants';
import { fmt, fullTs } from '@/lib/format';
import {
  useUserCampusCardOverview,
  useUserCampusCardTransactions,
} from '@/lib/user-cache';
import { useUser } from '@/lib/user-context';
import { rootRoute } from './__root';

export const userCardRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: '/user/card',
  component: UserCardPage,
});

function currentMonth(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
}

function monthLabel(month: string): string {
  const [year = '', value = '1'] = month.split('-');
  return `${year} 年 ${Number(value)} 月`;
}

function shiftMonth(month: string, delta: number): string {
  const [yearText = '0', valueText = '1'] = month.split('-');
  const date = new Date(Number(yearText), Number(valueText) - 1 + delta, 1);
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`;
}

function monthPoints(
  daily: Array<{ date: string; amount: number }>,
  month: string,
): SeriesPoint[] {
  const today = new Date();
  const current = currentMonth();
  const todayText = `${today.getFullYear()}-${String(today.getMonth() + 1).padStart(2, '0')}-${String(
    today.getDate(),
  ).padStart(2, '0')}`;
  return daily
    .filter((item) => month !== current || item.date <= todayText)
    .map((item) => ({
      x: new Date(`${item.date}T00:00:00`).getTime(),
      y: item.amount,
    }));
}

function UserCardPage() {
  const { ready, session } = useUser();
  if (!ready) {
    return (
      <div className={`${PAGE_CONTAINER_CLASSES} flex min-h-72 items-center justify-center`}>
        <span className="text-sm text-muted-foreground">正在恢复本地登录状态...</span>
      </div>
    );
  }
  if (!session) {
    return (
      <div className={PAGE_CONTAINER_CLASSES}>
        <Card>
          <CardHeader>
            <CardTitle>需要登录</CardTitle>
            <CardDescription>登录学校账号后才能查询校园卡余额和消费记录。</CardDescription>
          </CardHeader>
          <CardContent>
            <Link to="/user" className="text-sm font-medium text-primary hover:underline">
              前往登录
            </Link>
          </CardContent>
        </Card>
      </div>
    );
  }
  return <UserCardContent />;
}

function UserCardContent() {
  const { session } = useUser();
  const [month, setMonth] = React.useState(currentMonth);
  const [page, setPage] = React.useState(1);
  const queryClient = useQueryClient();
  const overviewQuery = useUserCampusCardOverview(month);
  const transactionsQuery = useUserCampusCardTransactions(
    month,
    page,
    20,
    overviewQuery.isSuccess,
  );

  React.useEffect(() => {
    document.title = '校园卡账单 · 宿舍电费监控';
    return () => {
      document.title = '校园卡服务 · 宿舍电费监控';
    };
  }, []);

  React.useEffect(() => {
    setPage(1);
  }, [month]);

  const overview = overviewQuery.data;
  const summary = overview?.summary;
  const card = overview?.card;
  const points = React.useMemo(
    () => monthPoints(summary?.daily ?? [], month),
    [summary?.daily, month],
  );
  const categoryMax = Math.max(0, ...(summary?.categories.map((item) => item.amount) ?? []));
  const pageCount = Math.max(1, transactionsQuery.data?.pages ?? 1);
  const current = Math.min(page, pageCount);

  function refresh() {
    void queryClient.invalidateQueries({ queryKey: ['user-data'] });
  }

  return (
    <div className={`${PAGE_CONTAINER_CLASSES} space-y-5`}>
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <p className="text-xs font-medium text-primary">校园卡消费</p>
          <h1 className="mt-1 text-2xl font-semibold">余额与账单</h1>
          <p className="mt-1 text-sm text-muted-foreground">
            {monthLabel(month)} · 账号 {session?.sno}
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <div className="flex h-8 items-center rounded-md border border-border bg-card">
            <Button
              variant="ghost"
              size="icon-sm"
              title="上个月"
              aria-label="上个月"
              onClick={() => setMonth(shiftMonth(month, -1))}
            >
              <IconChevronLeft />
            </Button>
            <span className="min-w-24 px-1 text-center text-xs font-medium">{monthLabel(month)}</span>
            <Button
              variant="ghost"
              size="icon-sm"
              title="下个月"
              aria-label="下个月"
              disabled={month >= currentMonth()}
              onClick={() => setMonth(shiftMonth(month, 1))}
            >
              <IconChevronRight />
            </Button>
          </div>
          <Button variant="outline" size="sm" onClick={refresh}>
            <IconRefresh className={overviewQuery.isFetching ? 'animate-spin' : ''} />
            刷新
          </Button>
          <Link
            to="/user"
            className="inline-flex h-8 items-center gap-1.5 rounded-md px-2.5 text-xs font-medium text-muted-foreground hover:bg-muted hover:text-foreground"
          >
            <IconArrowLeft />
            返回
          </Link>
        </div>
      </div>

      {overviewQuery.error && (
        <p className="rounded-md border border-destructive/30 bg-destructive/5 px-3 py-2 text-xs text-destructive">
          {(overviewQuery.error as Error).message}
        </p>
      )}

      <section className="grid gap-3 sm:grid-cols-3">
        <MetricCard
          icon={<IconWallet />}
          label="校园卡余额"
          value={card ? `¥${fmt(card.total_balance)}` : '—'}
          detail={
            card?.cards.length
              ? `${card.cards.length} 张卡${card.total_debt ? ` · 待缴 ¥${fmt(card.total_debt)}` : ''}`
              : '暂无卡片信息'
          }
          loading={overviewQuery.isLoading}
        />
        <MetricCard
          icon={<IconTrendingDown />}
          label="本月支出"
          value={summary ? `¥${fmt(summary.expenses)}` : '—'}
          detail="消费与代扣合计"
          loading={overviewQuery.isLoading}
        />
        <MetricCard
          icon={<IconTrendingUp />}
          label="本月收入"
          value={summary ? `¥${fmt(summary.income)}` : '—'}
          detail={summary ? `净支出 ¥${fmt(summary.expenses - summary.income)}` : '—'}
          loading={overviewQuery.isLoading}
        />
      </section>

      <Card>
        <CardHeader>
          <CardTitle className="flex items-center gap-2">
            <IconCreditCard className="size-5 text-primary" />
            卡片余额
          </CardTitle>
          <CardDescription>金额由学校校园卡服务实时查询。</CardDescription>
        </CardHeader>
        <CardContent>
          {overviewQuery.isLoading ? (
            <p className="py-8 text-center text-xs text-muted-foreground">加载中...</p>
          ) : card?.cards.length ? (
            <div className="grid gap-3 md:grid-cols-2">
              {card.cards.map((item) => (
                <div key={`${item.account}-${item.name}`} className="rounded-lg border border-border p-4">
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div>
                      <p className="text-sm font-medium">{item.name}</p>
                      <p className="mt-0.5 font-mono text-xs text-muted-foreground">{item.account}</p>
                    </div>
                    <Badge
                      variant="outline"
                      className={
                        item.lost || item.frozen
                          ? 'border-status-down-border bg-status-down-bg text-status-down-text'
                          : undefined
                      }
                    >
                      {item.lost ? '已挂失' : item.frozen ? '已冻结' : '正常'}
                    </Badge>
                  </div>
                  <p className="mt-4 text-3xl font-semibold tabular-nums">¥{fmt(item.balance)}</p>
                  <div className="mt-3 grid gap-1 text-xs text-muted-foreground sm:grid-cols-2">
                    <span>卡余额 ¥{fmt(item.card_balance)}</span>
                    <span>未结算 ¥{fmt(item.pending_amount)}</span>
                    {item.debt_amount ? <span>待缴金额 ¥{fmt(item.debt_amount)}</span> : null}
                  </div>
                  {item.accounts?.length ? (
                    <div className="mt-3 space-y-1 border-t border-border pt-3 text-xs">
                      {item.accounts.map((account) => (
                        <div key={`${account.type}-${account.name}`} className="flex justify-between gap-3">
                          <span className="text-muted-foreground">{account.name || '电子账户'}</span>
                          <span className="tabular-nums">¥{fmt(account.balance)}</span>
                        </div>
                      ))}
                    </div>
                  ) : null}
                </div>
              ))}
            </div>
          ) : (
            <p className="py-8 text-center text-xs text-muted-foreground">学校未返回校园卡信息</p>
          )}
        </CardContent>
      </Card>

      <section className="grid gap-5 lg:grid-cols-[minmax(0,1.5fr)_minmax(280px,1fr)]">
        <Card>
          <CardHeader>
            <CardTitle className="flex items-center gap-2">
              <IconChartBar className="size-5 text-primary" />
              每日支出
            </CardTitle>
            <CardDescription>{monthLabel(month)}消费走势</CardDescription>
          </CardHeader>
          <CardContent>
            <TimeSeriesChart
              data={points}
              color={PALETTE[1]}
              height={250}
              unit="元"
              formatValue={(value) => `¥${fmt(value)}`}
              formatAxis={(value) => `¥${fmt(value)}`}
              emptyText={overviewQuery.isLoading ? '加载中...' : '本月暂无支出'}
              aria-label="校园卡每日支出曲线"
            />
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <CardTitle>消费分类</CardTitle>
            <CardDescription>{monthLabel(month)}支出构成</CardDescription>
          </CardHeader>
          <CardContent className="space-y-4">
            {summary?.categories.length ? (
              summary.categories.map((item, index) => (
                <div key={`${item.name}-${index}`}>
                  <div className="mb-1.5 flex items-center justify-between gap-3 text-sm">
                    <span className="truncate">{item.name}</span>
                    <span className="shrink-0 font-medium tabular-nums">¥{fmt(item.amount)}</span>
                  </div>
                  <div className="h-2 overflow-hidden rounded-full bg-muted">
                    <div
                      className="h-full rounded-full"
                      style={{
                        width: `${categoryMax ? Math.max(3, (item.amount / categoryMax) * 100) : 0}%`,
                        background: PALETTE[index % PALETTE.length],
                      }}
                    />
                  </div>
                </div>
              ))
            ) : (
              <p className="py-8 text-center text-xs text-muted-foreground">
                {overviewQuery.isLoading ? '加载中...' : '本月暂无分类数据'}
              </p>
            )}
          </CardContent>
        </Card>
      </section>

      <Card>
        <CardHeader className="flex-row flex-wrap items-center justify-between gap-2">
          <div>
            <CardTitle>交易记录</CardTitle>
            <CardDescription>
              {transactionsQuery.data ? `共 ${transactionsQuery.data.total} 条` : '按月查询'}
            </CardDescription>
          </div>
          <span className="text-xs text-muted-foreground">
            {transactionsQuery.data ? `第 ${current}/${pageCount} 页` : '—'}
          </span>
        </CardHeader>
        <CardContent>
          {transactionsQuery.error && (
            <p className="mb-3 rounded-md border border-destructive/30 bg-destructive/5 px-3 py-2 text-xs text-destructive">
              {(transactionsQuery.error as Error).message}
            </p>
          )}
          {transactionsQuery.isLoading ? (
            <p className="py-10 text-center text-xs text-muted-foreground">加载中...</p>
          ) : transactionsQuery.data?.records.length ? (
            <TransactionViews records={transactionsQuery.data.records} />
          ) : (
            <p className="py-10 text-center text-xs text-muted-foreground">本月暂无交易记录</p>
          )}

          <div className="mt-4 flex flex-wrap items-center justify-end gap-2 text-xs text-muted-foreground">
            <Button
              variant="outline"
              size="sm"
              disabled={current <= 1 || transactionsQuery.isFetching}
              onClick={() => setPage((value) => Math.max(1, value - 1))}
            >
              上一页
            </Button>
            <span className="tabular-nums">
              {transactionsQuery.data ? `${current} / ${pageCount}` : '0 / 0'}
            </span>
            <Button
              variant="outline"
              size="sm"
              disabled={current >= pageCount || transactionsQuery.isFetching}
              onClick={() => setPage((value) => Math.min(pageCount, value + 1))}
            >
              下一页
            </Button>
          </div>
        </CardContent>
      </Card>
    </div>
  );
}

function MetricCard({
  icon,
  label,
  value,
  detail,
  loading,
}: {
  icon: React.ReactNode;
  label: string;
  value: string;
  detail: string;
  loading: boolean;
}) {
  return (
    <div className="rounded-lg border border-border bg-card p-4 shadow-xs">
      <div className="flex items-center gap-2 text-xs font-medium text-muted-foreground">
        <span className="text-primary [&>svg]:size-4">{icon}</span>
        {label}
      </div>
      <div className="mt-3 text-2xl font-semibold tabular-nums">
        {loading ? <span className="block h-8 w-28 animate-pulse rounded bg-muted" /> : value}
      </div>
      <p className="mt-1 text-xs text-muted-foreground">{detail}</p>
    </div>
  );
}

function TransactionViews({
  records,
}: {
  records: import('@/lib/user-api').CampusCardTransaction[];
}) {
  return (
    <>
      <div className="hidden sm:block">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>时间</TableHead>
              <TableHead>商户/项目</TableHead>
              <TableHead>分类</TableHead>
              <TableHead className="text-right">金额</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {records.map((item, index) => (
              <TableRow key={`${item.time}-${item.merchant}-${index}`}>
                <TableCell className="whitespace-nowrap text-xs text-muted-foreground">
                  {item.time ? fullTs(item.time) : '—'}
                </TableCell>
                <TableCell className="max-w-72 truncate" title={item.merchant}>
                  {item.merchant || '—'}
                </TableCell>
                <TableCell>{item.type}</TableCell>
                <TableCell
                  className={
                    item.direction === 'income'
                      ? 'text-right font-medium text-status-operational-text'
                      : 'text-right font-medium'
                  }
                >
                  <TransactionAmountText item={item} />
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
      <div className="divide-y divide-border sm:hidden">
        {records.map((item, index) => (
          <div key={`${item.time}-${item.merchant}-${index}`} className="py-3 first:pt-0 last:pb-0">
            <div className="flex items-start justify-between gap-3">
              <div className="min-w-0">
                <p className="truncate text-sm font-medium" title={item.merchant}>
                  {item.merchant || '—'}
                </p>
                <p className="mt-1 text-xs text-muted-foreground">
                  {item.time ? fullTs(item.time) : '—'} · {item.type}
                </p>
              </div>
              <span
                className={
                  item.direction === 'income'
                    ? 'shrink-0 text-sm font-medium text-status-operational-text'
                    : 'shrink-0 text-sm font-medium'
                }
              >
                <TransactionAmountText item={item} />
              </span>
            </div>
          </div>
        ))}
      </div>
    </>
  );
}

function TransactionAmountText({
  item,
}: {
  item: import('@/lib/user-api').CampusCardTransaction;
}) {
  return <>{item.direction === 'income' ? '+' : '-'}¥{fmt(item.amount)}</>;
}
