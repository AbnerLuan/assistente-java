// Spec AG3, CAG3.2 (mover para horário ocupado: prévia, conflito, "Encaixar mesmo assim" e confirmação) e DAG3.5/DAG3.6 (sugestões e "Outro horário" ao mover).
import { BASE, Tela, abrirAgenda, clicar, comp, dialogo, digitar, estabilizar, limparJanelas, pedido, simularDialogo, texto } from '../../test/ag3';

let restaurar: () => void;
beforeEach(() => (restaurar = simularDialogo()));
afterEach(() => {
  limparJanelas();
  restaurar();
});

const PREVIA = { fim: '2026-12-10T17:00:00-04:00', recursos: [{ id: 1, tipo: 'profissional', nome: 'Carla' }], conflitos: [], avisos: [] };
const CONFLITO = { compromisso_id: 9, inicio: '2026-12-10T16:00:00-04:00', fim: '2026-12-10T17:00:00-04:00', contato_nome: 'Bia', servico_nome: 'Limpeza de pele', recurso_nome: 'Carla' };

async function abrirMover(t: Tela): Promise<HTMLElement> {
  await clicar(t, '[data-compromisso="1"]', t.el);
  await clicar(t, '[data-acao="mover"]', dialogo()!);
  const d = dialogo()!;
  expect(d.querySelector('[data-dialogo="mover"]')).toBeTruthy();
  return d;
}

describe('Agenda: mover (CAG3.2)', () => {
  it('pede as sugestões do dia do serviço para quem já atende e mostra o "Outro horário"', async () => {
    const t = await abrirAgenda({ compromissos: [comp()] });
    const d = await abrirMover(t);
    const h = t.http.expectOne((r) => r.url === `${BASE}/horarios`);
    expect(h.request.params.get('servico_id')).toBe('10');
    expect(h.request.params.get('recurso_id')).toBe('1');
    // o próprio compromisso não conta como ocupado nas sugestões
    expect(h.request.params.get('compromisso_id')).toBe('1');
    expect(h.request.params.get('data')).toBe('2026-12-10');
    h.flush([{ inicio: '2026-12-10T16:00:00-04:00', fim: '2026-12-10T17:00:00-04:00', data_local: '2026-12-10', hora_local: '16:00', recursos: [], texto: 'quinta, 10/12, às 16:00' }]);
    await estabilizar(t.fixture, 3);
    expect(d.querySelector('[data-campo="hora"]')).toBeTruthy();
    expect(d.querySelectorAll('[data-sugestao]').length).toBe(1);
  });

  it('livre (sem serviço): sem sugestões, só a hora digitada, e a prévia leva a duração do compromisso', async () => {
    const livre = comp({ servico: null, titulo: 'Reunião', fim: '2026-12-10T15:45:00-04:00', hora_fim_local: '15:45' });
    const t = await abrirAgenda({ compromissos: [livre] });
    const d = await abrirMover(t);
    t.http.expectNone((r) => r.url === `${BASE}/horarios`);
    digitar(d.querySelector('[data-campo="hora"]'), '17:00');
    await estabilizar(t.fixture, 4);
    const previa = pedido(t.http, 'POST', '/compromissos/previa');
    expect(previa.request.body).toMatchObject({ compromisso_id: 1, servico_id: null, titulo: 'Reunião', duracao_min: 45, inicio: '2026-12-10T17:00' });
  });

  it('mover sem conflito: prévia com compromisso_id, depois POST /mover com o horário local e encaixe falso', async () => {
    const t = await abrirAgenda({ compromissos: [comp()] });
    const d = await abrirMover(t);
    t.http.expectOne((r) => r.url === `${BASE}/horarios`).flush([]);
    digitar(d.querySelector('[data-campo="hora"]'), '16:00');
    await estabilizar(t.fixture, 4);
    const previa = pedido(t.http, 'POST', '/compromissos/previa');
    expect(previa.request.body.compromisso_id).toBe(1);
    previa.flush(PREVIA);
    await estabilizar(t.fixture, 3);
    await clicar(t, '[data-mover]', d);
    const post = pedido(t.http, 'POST', '/compromissos/1/mover');
    expect(post.request.body).toEqual({ inicio: '2026-12-10T16:00', encaixe: false });
    post.flush(comp({ inicio: '2026-12-10T16:00:00-04:00', hora_local: '16:00' }));
    await estabilizar(t.fixture, 4);
    expect(dialogo()).toBeNull();
    expect(texto(t.el.querySelector('[data-aviso-da-acao]'))).toBe('Horário movido.');
  });

  it('conflito: mostra quem está no horário, esconde "Mover" e só move com "Encaixar mesmo assim" e a confirmação', async () => {
    const t = await abrirAgenda({ compromissos: [comp()] });
    const d = await abrirMover(t);
    t.http.expectOne((r) => r.url === `${BASE}/horarios`).flush([]);
    digitar(d.querySelector('[data-campo="hora"]'), '16:00');
    await estabilizar(t.fixture, 4);
    pedido(t.http, 'POST', '/compromissos/previa').flush({ ...PREVIA, conflitos: [CONFLITO] });
    await estabilizar(t.fixture, 3);
    expect(texto(d.querySelector('[data-conflitos]'))).toContain('16:00, Bia, Limpeza de pele, com Carla');
    expect(d.querySelector('[data-mover]')).toBeNull();

    t.confirmacao.resposta = false;
    await clicar(t, '[data-encaixar]', d);
    t.http.expectNone((r) => r.url === `${BASE}/compromissos/1/mover`);
    t.confirmacao.resposta = true;
    await clicar(t, '[data-encaixar]', d);
    expect(t.confirmacao.perguntas.at(-1)?.mensagem).toBe('Vai ficar mais de um atendimento no mesmo horário com Bia. Confirmar o encaixe?');
    const post = pedido(t.http, 'POST', '/compromissos/1/mover');
    expect(post.request.body.encaixe).toBe(true);
    post.flush(comp({ encaixe: true }));
    await estabilizar(t.fixture, 3);
    expect(dialogo()).toBeNull();
  });

  it('o 409 do servidor mostra os conflitos e deixa o diálogo aberto: o original fica intacto na tela', async () => {
    const t = await abrirAgenda({ compromissos: [comp()] });
    const d = await abrirMover(t);
    t.http.expectOne((r) => r.url === `${BASE}/horarios`).flush([]);
    digitar(d.querySelector('[data-campo="hora"]'), '16:00');
    await estabilizar(t.fixture, 4);
    pedido(t.http, 'POST', '/compromissos/previa').flush(PREVIA);
    await estabilizar(t.fixture, 3);
    await clicar(t, '[data-mover]', d);
    pedido(t.http, 'POST', '/compromissos/1/mover').flush(
      { detail: 'Esse horário já está ocupado.', codigo: 'horario_ocupado', conflitos: [CONFLITO], alternativas: [] },
      { status: 409, statusText: 'Conflict' },
    );
    await estabilizar(t.fixture, 3);
    expect(dialogo()).toBeTruthy();
    expect(texto(d.querySelector('[data-erro="geral"]'))).toContain('Esse horário já está ocupado.');
    expect(d.querySelector('[data-encaixar]')).toBeTruthy();
    // Na grade o compromisso continua onde estava
    expect(t.el.querySelector('[data-compromisso="1"]')?.getAttribute('aria-label')).toContain('15:00 a 16:00');
  });
});
