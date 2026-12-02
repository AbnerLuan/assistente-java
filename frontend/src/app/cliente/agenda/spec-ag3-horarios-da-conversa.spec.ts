// Spec AG3, CAG3.5 no front: o cartão "Horários" da conversa A mostra só os compromissos de A (a tela pede por conversa_id) e "Marcar" abre o diálogo com o
// contato de A já escolhido; sem o item `agenda` no menu não há cartão nem chamada; 404 (número fora da agenda) esconde o cartão.
import { TestBed } from '@angular/core/testing';
import { HorariosDaConversa } from './horarios-da-conversa';
import { PAINEL_AG3, BASE, calendario, clicar, comp, dialogo, estabilizar, eu, limparJanelas, pedido, preparar, simularDialogo, texto } from '../../test/ag3';

let restaurar: () => void;
beforeEach(() => (restaurar = simularDialogo()));
afterEach(() => {
  limparJanelas();
  restaurar();
});

async function abrirCartao(conversaId: number, opcoes: Parameters<typeof preparar>[0] = {}, respostas: unknown = []) {
  const { http } = preparar(opcoes);
  const fixture = TestBed.createComponent(HorariosDaConversa);
  fixture.componentRef.setInput('conversaId', conversaId);
  fixture.componentRef.setInput('nome', 'Ana');
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  const pedidos = http.match((r) => r.url === `${BASE}/compromissos` && r.method === 'GET');
  if (Array.isArray(respostas) || (respostas as { status?: number }).status === undefined) pedidos.forEach((p) => p.flush(respostas as object));
  else pedidos.forEach((p) => p.flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' }));
  await estabilizar(fixture, 3);
  return { fixture, el: fixture.nativeElement as HTMLElement, http, pedidos };
}

describe('Agenda: cartão Horários da conversa (CAG3.5)', () => {
  it('pede só os compromissos desta conversa (conversa_id) e mostra dia, hora, serviço, quem atende e situação, com link para a agenda', async () => {
    const t = await abrirCartao(7, {}, [
      comp({ id: 2, situacao: 'pendente', data_local: '2026-12-12', inicio: '2026-12-12T09:00:00-04:00', hora_local: '09:00' }),
      comp({ id: 1 }),
    ]);
    expect(t.pedidos.length).toBe(1);
    expect(t.pedidos[0].request.params.get('conversa_id')).toBe('7');
    expect(t.pedidos[0].request.params.has('de')).toBe(false);
    const linhas = Array.from(t.el.querySelectorAll('[data-horario]'));
    // mais cedo primeiro
    expect(linhas.map((l) => l.getAttribute('data-compromisso'))).toEqual(['1', '2']);
    expect(texto(linhas[0])).toContain('10/12 às 15:00, Limpeza de pele, com Carla');
    expect(texto(linhas[1])).toContain('pendente');
    const link = linhas[0].querySelector('a')!;
    expect(link.getAttribute('href')).toBe('/cliente/agenda?visao=lista&data=2026-12-10');
  });

  it('duas conversas com o mesmo nome e telefone: cada cartão pede a sua conversa e mostra o que o servidor devolveu para ela', async () => {
    const a = await abrirCartao(7, {}, [comp({ id: 1 })]);
    const b = await abrirCartao(8, {}, [comp({ id: 5, hora_local: '10:00' })]);
    expect(a.pedidos[0].request.params.get('conversa_id')).toBe('7');
    expect(b.pedidos[0].request.params.get('conversa_id')).toBe('8');
    expect(a.el.querySelector('[data-horario]')?.getAttribute('data-compromisso')).toBe('1');
    expect(b.el.querySelector('[data-horario]')?.getAttribute('data-compromisso')).toBe('5');
  });

  it('no máximo 5, sem horários: diz que não há', async () => {
    const seis = Array.from({ length: 6 }, (_, i) => comp({ id: i + 1, hora_local: `1${i}:00`, inicio: `2026-12-10T1${i}:00:00-04:00` }));
    const t = await abrirCartao(7, {}, seis);
    expect(t.el.querySelectorAll('[data-horario]').length).toBe(5);
    const vazio = await abrirCartao(7, {}, []);
    expect(texto(vazio.el.querySelector('[data-sem-horarios]'))).toBe('Nenhum horário marcado para esta conversa.');
  });

  it('"Marcar" abre o diálogo com o contato desta conversa já escolhido e grava o conversa_id dela', async () => {
    const t = await abrirCartao(7, {}, []);
    await clicar(t, '[data-marcar]', t.el);
    pedido(t.http, 'GET', '').flush(calendario());
    await estabilizar(t.fixture, 3);
    const d = dialogo()!;
    expect(d).toBeTruthy();
    expect((d.querySelector('[data-campo="nome"]') as HTMLInputElement).value).toBe('Ana');
    // O contato está fixo: sem busca nem telefone
    expect(d.querySelector('[data-campo="busca"]')).toBeNull();
    expect(d.querySelector('[data-campo="telefone"]')).toBeNull();
    const s = d.querySelector('[data-campo="servico"]') as HTMLSelectElement;
    s.value = '11';
    s.dispatchEvent(new Event('change', { bubbles: true }));
    await estabilizar(t.fixture, 3);
    t.http.match((r) => r.url === `${BASE}/horarios`).forEach((r) => r.flush([]));
    const hora = d.querySelector('[data-campo="hora"]') as HTMLInputElement;
    hora.value = '11:00';
    hora.dispatchEvent(new Event('input', { bubbles: true }));
    await estabilizar(t.fixture, 4);
    pedido(t.http, 'POST', '/compromissos/previa').flush({ fim: '2026-12-10T11:30:00-04:00', recursos: [], conflitos: [], avisos: [] });
    await estabilizar(t.fixture, 3);
    await clicar(t, '[data-marcar]', d);
    expect(pedido(t.http, 'POST', '/compromissos').request.body.contato).toEqual({ conversa_id: 7, nome: 'Ana' });
  });

  it('sem agenda editar, o botão "Marcar" não aparece', async () => {
    const t = await abrirCartao(7, { eu: eu({ agenda: 'ver' }) }, []);
    expect(t.el.querySelector('[data-horarios]')).toBeTruthy();
    expect(t.el.querySelector('[data-marcar]')).toBeNull();
  });

  it('sem o item `agenda` no menu não há cartão nem chamada', async () => {
    const t = await abrirCartao(7, { painel: { ...PAINEL_AG3, menu: ['inicio', 'conversas', 'conta'] } }, []);
    expect(t.pedidos.length).toBe(0);
    expect(t.el.querySelector('[data-horarios]')).toBeNull();
  });

  it('conversa de número que não aponta para a agenda (404): o cartão não aparece', async () => {
    const t = await abrirCartao(7, {}, { status: 404 });
    expect(t.el.querySelector('[data-horarios]')).toBeNull();
  });

  it('erro de leitura: o cartão diz que não conseguiu ler, sem inventar horário', async () => {
    const { http } = preparar();
    const fixture = TestBed.createComponent(HorariosDaConversa);
    fixture.componentRef.setInput('conversaId', 7);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne((r) => r.url === `${BASE}/compromissos`).flush({ detail: 'erro' }, { status: 500, statusText: 'erro' });
    await estabilizar(fixture, 3);
    expect(texto(fixture.nativeElement.querySelector('[data-erro="horarios"]'))).toBe('Não foi possível ler os horários agora.');
    expect(fixture.nativeElement.querySelector('[data-horario]')).toBeNull();
  });
});
