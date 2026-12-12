import sys, re
p = '30_输出控制器.html'
s = open(p, encoding='utf-8').read()


def cut(start_marker, end_marker, replacement=''):
    global s
    i = s.find(start_marker)
    if i < 0:
        print('MISS start:', start_marker[:50].encode('unicode_escape').decode()); sys.exit(1)
    j = s.find(end_marker, i)
    if j < 0:
        print('MISS end:', end_marker[:50].encode('unicode_escape').decode()); sys.exit(1)
    s = s[:i] + replacement + s[j:]


# 1) 旧单块上传辅助函数 → 迷你格渲染
cut('function sameAsUpload(){', 'function renderLeft(){',
    '''function miniCells(list, cur){
  let out = '';
  for (let i = 0; i < 128; i++){
    const has = i < list.length;
    out += `<span class="mc ${has ? '' : 'empty'} ${i === cur ? 'cur' : ''}" data-mc="${i}">${has ? hex2(list[i]) : '··'}</span>`;
  }
  return out;
}
''')

# 2) 旧滑杆 input 处理器整段删掉
cut("$('left').addEventListener('input'", "/* 右栏 */")

# 3) 旧 upact / 声明 分支删掉
cut("  const ua = e.target.closest('[data-upact]');", "  const b = e.target.closest('button');")

# 4) 旧草稿点击删掉
cut("$('left').addEventListener('pointerdown'", "\n/* 键盘 */")

# 5) 键盘里的草稿编辑 → 弹窗编辑
cut("  if (mode === 'dynamic' && uCur >= 0", "  if (e.target && /INPUT|SELECT|TEXTAREA/.test(e.target.tagName) && e.target.type !== 'range') return;",
    '''  if (modal && modal.kind === 'up' && modal.cur >= 0 && /^[0-9a-fA-F]$/.test(e.key) &&
      !(e.target && /INPUT|TEXTAREA/.test(e.target.tagName))){
    e.preventDefault();
    if (modal.cur >= modal.draft.length){
      const nb = new Uint8Array(modal.cur + 1);
      nb.set(modal.draft);
      modal.draft = nb;
    }
    modal.draft[modal.cur] = parseInt(e.key, 16);
    modal.source = '手动';
    if (modal.cur < modal.draft.length - 1) modal.cur++;
    renderUpModal();
    return;
  }
  if (e.key === 'Escape' && modal){ closeModal(); return; }
''')

# 6) 容量更新用右下角的元素
cut("function updateCap(){", "/* ================= 第 4 段：交互 ================= */",
    '''function updateCap(){
  const used = uploadBytes(), over = used > STICK_LIMIT;
  const bar = $('capBarR');
  if (bar){
    bar.classList.toggle('over', over);
    const i = bar.querySelector('i');
    if (i) i.style.width = Math.min(100, used / STICK_LIMIT * 100) + '%';
  }
  const b = $('capUsedR'); if (b) b.textContent = fmtB(used) + ' / 4 KB';
  const g = $('gateR');
  if (g){ g.classList.toggle('on', over); g.textContent = over ? ('内存不足：上传区合计超出 ' + (used - STICK_LIMIT) + ' 字节') : ''; }
  renderStats();
}
''')

open(p, 'w', encoding='utf-8').write(s)
print('old handlers removed')