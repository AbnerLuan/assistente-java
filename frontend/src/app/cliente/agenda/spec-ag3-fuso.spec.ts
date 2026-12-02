// Spec AG3, CAG3.8 no front: agenda em America/Manaus (UTC-4) e processo de teste em America/Sao_Paulo (UTC-3): o compromisso das 08:00 de Manaus aparece
// às 08:00 na grade, na Lista e no cartão da conversa; marcar às 08:00 manda a hora de parede (o servidor grava 12:00Z); a linha do "agora" usa a hora de Manaus.
import { TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { HorariosDaConversa } from './horarios-da-conversa';
import { BASE, abrirAgenda, clicar, comp, dialogo, digitar, estabilizar, limparJanelas, pedido, preparar, simularDialogo, texto } from '../../test/ag3';

const processo = (globalThis as unknown as { process: { env: Record<string, string | undefined> } }).process;
let tzOriginal: string | undefined;
let restaurar: () => void;

beforeEach(() => {
  restaurar = simularDialogo();
  tzOriginal = processo.env['TZ'];
  processo.env['TZ'] = 'America/Sao_Paulo';
});
afterEach(() => {
  limparJanelas();
  restaurar();
  vi.useRealTimers();
  if (tzOriginal === undefined) delete processo.env['TZ'];
  else processo.env['TZ'] = tzOriginal;
});

const DE_MANAUS = comp({
  inicio: '2026-12-10T08:00:00-04:00',
  fim: '2026-12-10T09:00:00-04:00',
  hora_local: '08:00',
  hora_fim_local: '09:00',
});

describe('Agenda: fuso (CAG3.8)', () => {
  it('o processo de teste está em outro fuso que a agenda (o teste mede o que deve)', () => {
    expect(new Date('2026-12-10T12:00:00Z').getHours()).toBe(9);
  });

  it('o compromisso das 08:00 de Manaus aparece às 08:00 na grade: no topo da faixa e com o rótulo certo', async () => {
    const t = await abrirAgenda({ compromissos: [DE_MANAUS] });
    const cartao = t.el.querySelector('[data-compromisso="1"]')!;
    expect(cartao.getAttribute('aria-label')).toContain('08:00 a 09:00');
    // A faixa cresce para caber 08:00 (o expediente começa às 09:00): o cartão fica no topo
    const posicao = cartao.closest('.cal-posicao') as HTMLElement;
    expect(posicao.style.top).toBe('0%');
    expect(texto(t.el.querySelector('.cal-horas'))).toContain('08:00');
  });

  it('na Lista o mesmo compromisso também aparece às 08:00 e no dia de Manaus', async () => {
    const t = await abrirAgenda({ url: '/cliente/agenda?visao=lista&data=2026-12-10', compromissos: [DE_MANAUS] });
    const cartao = t.el.querySelector('[data-lista] [data-compromisso="1"]')!;
    expect(cartao.getAttribute('aria-label')).toContain('08:00 a 09:00');
    expect(t.el.querySelector('[data-dia="2026-12-10"]')).toBeTruthy();
  });

  it('a linha do "agora" usa a hora de Manaus, não a do navegador', async () => {
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(new Date('2026-12-10T12:30:00Z'));
    const t = await abrirAgenda({ compromissos: [DE_MANAUS] });
    // 12:30Z = 08:30 em Manaus (09:30 em São Paulo)
    const linha = t.el.querySelector('[data-agora]')!;
    expect(linha.getAttribute('data-agora')).toBe('08:30');
  });

  it('o cartão da conversa mostra o horário de Manaus', async () => {
    preparar();
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(HorariosDaConversa);
    fixture.componentRef.setInput('conversaId', 7);
    fixture.detectChanges();
    http.expectOne((r) => r.url === `${BASE}/compromissos`).flush([DE_MANAUS]);
    await estabilizar(fixture, 3);
    expect(texto(fixture.nativeElement.querySelector('[data-horario]'))).toContain('10/12 às 08:00');
  });

  it('marcar às 08:00 manda a hora de parede da agenda, sem Z e sem deslocamento (o servidor grava 12:00Z)', async () => {
    const t = await abrirAgenda({});
    await clicar(t, '[data-marcar]', t.el);
    const d = dialogo()!;
    await clicar(t, '[data-contato="novo"]', d);
    digitar(d.querySelector('[data-campo="nome"]'), 'Ana');
    const s = d.querySelector('[data-campo="servico"]') as HTMLSelectElement;
    s.value = '10';
    s.dispatchEvent(new Event('change', { bubbles: true }));
    await estabilizar(t.fixture, 3);
    t.http.match((r) => r.url === `${BASE}/horarios`).forEach((r) => r.flush([]));
    digitar(d.querySelector('[data-campo="hora"]'), '08:00');
    await estabilizar(t.fixture, 4);
    pedido(t.http, 'POST', '/compromissos/previa').flush({ fim: '2026-12-10T09:00:00-04:00', recursos: [], conflitos: [], avisos: [] });
    await estabilizar(t.fixture, 3);
    await clicar(t, '[data-marcar]', d);
    const inicio = pedido(t.http, 'POST', '/compromissos').request.body.inicio as string;
    expect(inicio).toBe('2026-12-10T08:00');
    expect(inicio).not.toMatch(/Z|[+-]\d\d:\d\d$/);
  });
});
