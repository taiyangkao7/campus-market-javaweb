/* 统计页柱状图：数据来自 /admin/statistics/chart-data（同源、Post 无 CSRF 需求），
   ECharts 或接口不可用时把图表隐藏，保留下方文字表格。 */
(function () {
  var chartNode = document.getElementById('shop-trade-chart');
  if (!chartNode) return;
  var panel = chartNode.closest('.chart-panel');
  var script = document.querySelector('script[src*="admin-statistics"][data-endpoint]');
  var endpoint = script ? script.getAttribute('data-endpoint') : null;

  function fallback() {
    chartNode.hidden = true;
    var hint = panel && panel.querySelector('.chart-fallback');
    if (hint) hint.hidden = false;
  }

  function dayLabel(value) {
    return String(value).slice(5);
  }

  function render(rows) {
    if (!window.echarts || !rows || !rows.length) { fallback(); return; }
    var chart = window.echarts.init(chartNode);
    chart.setOption({
      aria: { enabled: true },
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      legend: { data: ['上架商铺', '成交商品'], top: 0, right: 0, textStyle: { color: '#76827a' } },
      grid: { left: 8, right: 8, top: 44, bottom: 8, containLabel: true },
      xAxis: {
        type: 'category',
        data: rows.map(function (row) { return row.date; }),
        axisTick: { show: false },
        axisLine: { lineStyle: { color: '#e4ece7' } },
        axisLabel: { color: '#76827a', formatter: dayLabel }
      },
      yAxis: { type: 'value', minInterval: 1, axisLabel: { color: '#76827a' }, splitLine: { lineStyle: { color: '#e4ece7' } } },
      series: [
        { name: '上架商铺', type: 'bar', data: rows.map(function (row) { return row.shops; }), barMaxWidth: 22, itemStyle: { color: '#41855b', borderRadius: [4, 4, 0, 0] } },
        { name: '成交商品', type: 'bar', data: rows.map(function (row) { return row.sold; }), barMaxWidth: 22, itemStyle: { color: '#c8a03c', borderRadius: [4, 4, 0, 0] } }
      ]
    });
    if (window.ResizeObserver) { new ResizeObserver(function () { chart.resize(); }).observe(chartNode); }
    else { window.addEventListener('resize', function () { chart.resize(); }); }
  }

  if (!window.echarts || !endpoint) { fallback(); return; }
  var params = new URL(window.location.href).searchParams;
  var query = [];
  ['days', 'from', 'to'].forEach(function (key) {
    var value = params.get(key);
    if (value) query.push(key + '=' + encodeURIComponent(value));
  });
  var url = query.length ? endpoint + '?' + query.join('&') : endpoint;
  window.Campus.request(url)
    .then(function (data) { render(data && data.dailyShopAndSold); })
    .catch(function () { fallback(); });
})();
