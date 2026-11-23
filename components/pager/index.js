// 公共分页条：页码翻页（每页固定条数，由页面传入 current/pages/total）
Component({
  properties: {
    current: { type: Number, value: 1 },
    pages: { type: Number, value: 1 },
    total: { type: Number, value: 0 }
  },

  methods: {
    onPrev() {
      if (this.data.current <= 1) return;
      this.triggerEvent('change', { page: this.data.current - 1 });
    },
    onNext() {
      if (this.data.current >= this.data.pages) return;
      this.triggerEvent('change', { page: this.data.current + 1 });
    }
  }
});
