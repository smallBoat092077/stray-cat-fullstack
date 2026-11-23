// 公共分页条：页码翻页（每页固定条数，由页面传入 current/pages/total）
// 支持：上一页/下一页、直接点选页码、点省略号从全部页码中选、输入页码跳转
function buildItems(current, pages) {
  const items = [];
  if (pages <= 7) {
    for (let i = 1; i <= pages; i++) items.push({ type: 'num', value: i });
    return items;
  }
  const set = new Set([1, pages, current - 1, current, current + 1]);
  if (current <= 4) [2, 3, 4, 5].forEach((n) => set.add(n));
  if (current >= pages - 3) [pages - 4, pages - 3, pages - 2, pages - 1].forEach((n) => set.add(n));
  const nums = Array.from(set)
    .filter((n) => n >= 1 && n <= pages)
    .sort((a, b) => a - b);
  let prev = 0;
  nums.forEach((n) => {
    if (n - prev > 1) items.push({ type: 'dots' });
    items.push({ type: 'num', value: n });
    prev = n;
  });
  if (prev < pages) items.push({ type: 'dots' });
  return items;
}

Component({
  properties: {
    current: { type: Number, value: 1 },
    pages: { type: Number, value: 1 },
    total: { type: Number, value: 0 }
  },

  data: {
    pageItems: [],
    allPages: [],
    jumpValue: ''
  },

  observers: {
    'current, pages': function (current, pages) {
      const totalPages = Math.max(1, pages || 1);
      const cur = Math.min(Math.max(1, current || 1), totalPages);
      const allPages = [];
      for (let i = 1; i <= totalPages; i++) allPages.push(i);
      this.setData({ pageItems: buildItems(cur, totalPages), allPages });
    }
  },

  methods: {
    go(page) {
      const totalPages = Math.max(1, this.data.pages || 1);
      const target = Math.min(Math.max(1, page), totalPages);
      if (!target || target === this.data.current) return;
      this.setData({ jumpValue: '' });
      this.triggerEvent('change', { page: target });
    },
    onPrev() {
      if (this.data.current <= 1) return;
      this.go(this.data.current - 1);
    },
    onNext() {
      if (this.data.current >= this.data.pages) return;
      this.go(this.data.current + 1);
    },
    onSelect(e) {
      this.go(Number(e.currentTarget.dataset.page));
    },
    onPickerChange(e) {
      const idx = Number(e.detail.value);
      const page = this.data.allPages[idx];
      if (page) this.go(page);
    },
    onJumpInput(e) {
      this.setData({ jumpValue: e.detail.value });
    },
    onJump() {
      const n = parseInt(this.data.jumpValue, 10);
      if (!n || isNaN(n)) {
        wx.showToast({ title: '请输入页码', icon: 'none' });
        return;
      }
      if (n < 1 || n > this.data.pages) {
        wx.showToast({ title: '页码超出范围', icon: 'none' });
        return;
      }
      this.go(n);
    }
  }
});
