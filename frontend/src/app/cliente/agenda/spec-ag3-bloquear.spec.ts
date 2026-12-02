// Spec AG3, CAG3.12 no front: "Bloquear" (dia inteiro de várias datas ou intervalo, para a agenda toda ou para uma pessoa) com a prévia dos compromissos do
// período, o 422 junto do campo, o bloqueio listrado na grade e o "Remover bloqueio".
import { BASE, Tela, abrirAgenda, bloq, clicar, comp, dialogo, digitar, estabilizar, limparJanelas, pedido, pendentes, simularDialogo, texto } from '../../test/ag3';

let restaurar: () => void;
beforeEach(() => (restaurar = simularDialogo()));
afterEach(() => {
  limparJanelas();
  restaurar();
});

async function abrirBloquear(t: Tela): Promise<HTMLElement> {
  await clicar(t, '[data-bloquear]', t.el);
  // A prévia do período padrão (hoje) sai ao abrir: nenhum compromisso
  pendentes(t.http, 'POST', '/bloqueios/previa').forEach((r) => r.flush({ compromissos: [] }));
  await estabilizar(t.fixture, 2);
  return dialogo()!;
}

function selecionar(d: HTMLElement, campo: string, valor: string): void {
  const s = d.querySelector(`[data-campo="${campo}"]`) as HTMLSelectElement;
  s.value = valor;
  s.dispatchEvent(new Event('change', { bubbles: true }));
}

describe('Agenda: bloquear (CAG3.12)', () => {
  it('dia inteiro de 22/12 a 02/01 para a Carla: antes de gravar avisa "Há 3 compromissos..." e grava o corpo certo', async () => {
    const t = await abrirAgenda({});
    const d = await abrirBloquear(t);
    selecionar(d, 'quem', '1');
    digitar(d.querySelector('[data-campo="de"]'), '2026-12-22');
    digitar(d.querySelector('[data-campo="ate"]'), '2027-01-02');
    digitar(d.querySelector('[data-campo="motivo"]'), 'Férias');
    await estabilizar(t.fixture, 4);
    const previa = pedido(t.http, 'POST', '/bloqueios/previa');
    expect(previa.request.body).toMatchObject({ recurso_id: 1, dia_inteiro: true, de: '2026-12-22', ate: '2027-01-02' });
    previa.flush({ compromissos: [comp({ id: 1 }), comp({ id: 2 }), comp({ id: 3 })] });
    await estabilizar(t.fixture, 3);
    expect(texto(d.querySelector('[data-previa-bloqueio]'))).toBe('Há 3 compromissos neste período. Eles continuam marcados: mova ou cancele um a um.');
    await clicar(t, '[data-bloquear]', d);
    const post = pedido(t.http, 'POST', '/bloqueios');
    expect(post.request.body).toEqual({ recurso_id: 1, dia_inteiro: true, de: '2026-12-22', ate: '2027-01-02', motivo: 'Férias' });
    post.flush(bloq({ id: 4, motivo: 'Férias' }), { status: 201, statusText: 'Created' });
    await estabilizar(t.fixture, 4);
    expect(dialogo()).toBeNull();
    expect(texto(t.el.querySelector('[data-aviso-da-acao]'))).toBe('Horário bloqueado.');
  });

  it('um compromisso só: a frase fica no singular; nenhum: não aparece', async () => {
    const t = await abrirAgenda({});
    const d = await abrirBloquear(t);
    digitar(d.querySelector('[data-campo="ate"]'), '2026-12-11');
    await estabilizar(t.fixture, 4);
    pedido(t.http, 'POST', '/bloqueios/previa').flush({ compromissos: [comp()] });
    await estabilizar(t.fixture, 3);
    expect(texto(d.querySelector('[data-previa-bloqueio]'))).toBe('Há 1 compromisso neste período. Ele continua marcado: mova ou cancele um a um.');
    digitar(d.querySelector('[data-campo="ate"]'), '2026-12-12');
    await estabilizar(t.fixture, 4);
    pedido(t.http, 'POST', '/bloqueios/previa').flush({ compromissos: [] });
    await estabilizar(t.fixture, 3);
    expect(d.querySelector('[data-previa-bloqueio]')).toBeNull();
  });

  it('intervalo: dia, início e fim; fim antes do início e período acima de 60 dias são recusados antes de chamar o servidor', async () => {
    const t = await abrirAgenda({});
    const d = await abrirBloquear(t);
    await clicar(t, '[data-tipo="intervalo"]', d);
    digitar(d.querySelector('[data-campo="inicio"]'), '12:00');
    digitar(d.querySelector('[data-campo="fim"]'), '10:00');
    await estabilizar(t.fixture, 3);
    expect(texto(d.querySelector('[data-erro="periodo"]'))).toBe('O fim precisa ser depois do começo.');
    expect((d.querySelector('[data-bloquear]') as HTMLButtonElement).disabled).toBe(true);
    t.http.expectNone((r) => r.url === `${BASE}/bloqueios/previa`);
    digitar(d.querySelector('[data-campo="fim"]'), '14:00');
    await estabilizar(t.fixture, 4);
    const previa = pedido(t.http, 'POST', '/bloqueios/previa');
    expect(previa.request.body).toMatchObject({ recurso_id: null, dia_inteiro: false, de: '2026-12-10', inicio: '12:00', fim: '14:00' });
    previa.flush({ compromissos: [] });
    await estabilizar(t.fixture, 3);

    await clicar(t, '[data-tipo="dia"]', d);
    digitar(d.querySelector('[data-campo="ate"]'), '2027-03-01');
    await estabilizar(t.fixture, 3);
    expect(texto(d.querySelector('[data-erro="periodo"]'))).toBe('O bloqueio pode ter até 60 dias.');
    digitar(d.querySelector('[data-campo="ate"]'), '2026-12-01');
    await estabilizar(t.fixture, 3);
    expect(texto(d.querySelector('[data-erro="periodo"]'))).toBe('O último dia não pode ser antes do primeiro.');
  });

  it('o 422 do servidor aparece junto do campo e o diálogo continua aberto', async () => {
    const t = await abrirAgenda({});
    const d = await abrirBloquear(t);
    await estabilizar(t.fixture, 3);
    await clicar(t, '[data-bloquear]', d);
    pedido(t.http, 'POST', '/bloqueios').flush({ detail: [{ loc: ['body', 'ate'], msg: 'O período não pode passar de 60 dias.' }] }, { status: 422, statusText: 'Unprocessable' });
    await estabilizar(t.fixture, 3);
    expect(dialogo()).toBeTruthy();
    expect(texto(d.querySelector('[data-erro="periodo"]'))).toBe('O período não pode passar de 60 dias.');
  });

  it('depois do 422 do servidor o botão segue valendo: novo clique tenta de novo, e editar limpa o erro', async () => {
    const t = await abrirAgenda({});
    const d = await abrirBloquear(t);
    await clicar(t, '[data-bloquear]', d);
    pedido(t.http, 'POST', '/bloqueios').flush({ detail: [{ loc: ['body', 'ate'], msg: 'O período não pode passar de 60 dias.' }] }, { status: 422, statusText: 'Unprocessable' });
    await estabilizar(t.fixture, 3);
    expect((d.querySelector('[data-bloquear]') as HTMLButtonElement).disabled).toBe(false);
    await clicar(t, '[data-bloquear]', d);
    pedido(t.http, 'POST', '/bloqueios').flush(bloq({ id: 9 }), { status: 201, statusText: 'Created' });
    await estabilizar(t.fixture, 4);
    expect(dialogo()).toBeNull();
  });

  it('editar o motivo depois do 422 limpa a mensagem do servidor', async () => {
    const t = await abrirAgenda({});
    const d = await abrirBloquear(t);
    await clicar(t, '[data-bloquear]', d);
    pedido(t.http, 'POST', '/bloqueios').flush({ detail: [{ loc: ['body', 'ate'], msg: 'Erro do servidor.' }] }, { status: 422, statusText: 'Unprocessable' });
    await estabilizar(t.fixture, 3);
    expect(d.querySelector('[data-erro="periodo"]')).toBeTruthy();
    digitar(d.querySelector('[data-campo="motivo"]'), 'Outro motivo');
    await estabilizar(t.fixture, 3);
    expect(d.querySelector('[data-erro="periodo"]')).toBeNull();
  });

  it('o motivo vem com o aviso de saúde e limite de 80', async () => {
    const t = await abrirAgenda({});
    const d = await abrirBloquear(t);
    expect(texto(d.querySelector('[data-aviso-saude]'))).toBe('Não escreva assunto de saúde aqui. Esta nota é só da equipe.');
    expect(d.querySelector('[data-campo="motivo"]')?.getAttribute('maxlength')).toBe('80');
  });

  it('o bloqueio aparece listrado na grade com o motivo e o texto "Bloqueado"; tocar pede a confirmação e remove (DELETE)', async () => {
    const t = await abrirAgenda({ bloqueios: [bloq({ id: 4, recurso_id: null, motivo: 'Feriado' })] });
    // agenda toda: uma faixa em cada coluna (Carla e Davi)
    const faixas = t.el.querySelectorAll('[data-bloqueio="4"]');
    expect(faixas.length).toBe(2);
    expect(texto(faixas[0])).toBe('Bloqueado: Feriado');
    expect(faixas[0].getAttribute('aria-label')).toBe('Bloqueado: Feriado');
    t.confirmacao.resposta = false;
    await clicar(t, faixas[0], t.el);
    t.http.expectNone((r) => r.method === 'DELETE');
    t.confirmacao.resposta = true;
    await clicar(t, faixas[0], t.el);
    expect(t.confirmacao.perguntas.at(-1)?.titulo).toBe('Remover bloqueio?');
    pedido(t.http, 'DELETE', '/bloqueios/4').flush(null, { status: 204, statusText: 'No Content' });
    await estabilizar(t.fixture, 4);
    expect(texto(t.el.querySelector('[data-aviso-da-acao]'))).toBe('Bloqueio removido.');
    expect(t.http.match((r) => r.url === `${BASE}/bloqueios` && r.method === 'GET').length).toBe(1);
  });
});
