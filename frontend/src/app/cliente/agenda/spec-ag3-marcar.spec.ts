// Spec AG3, CAG3.2 (fluxo do conflito e do encaixe no front), CAG3.8 (marcar às 08:00 grava a hora local) e CAG3.9 (contato da conversa, contato novo,
// compromisso livre, "Qualquer um", observação com o aviso). API simulada; nada grava de verdade.
import { BASE, Tela, abrirAgenda, bloq, calendario, clicar, comp, dialogo, digitar, estabilizar, limparJanelas, pedido, recursoCal, simularDialogo, texto } from '../../test/ag3';

let restaurar: () => void;
beforeEach(() => (restaurar = simularDialogo()));
afterEach(() => {
  limparJanelas();
  restaurar();
});

const sugestao = (hora: string) => ({
  inicio: `2026-12-10T${hora}:00-04:00`,
  fim: `2026-12-10T${hora}:00-04:00`,
  data_local: '2026-12-10',
  hora_local: hora,
  recursos: [{ id: 1, tipo: 'profissional' as const, nome: 'Carla' }],
  texto: `quinta, 10/12, às ${hora}`,
});

const PREVIA_LIVRE = { fim: '2026-12-10T16:00:00-04:00', recursos: [{ id: 1, tipo: 'profissional', nome: 'Carla' }], conflitos: [], avisos: [] };

async function abrirMarcar(t: Tela): Promise<HTMLElement> {
  await clicar(t, '[data-marcar]', t.el);
  const d = dialogo()!;
  expect(d).toBeTruthy();
  return d;
}

async function escolherServico(t: Tela, d: HTMLElement, valor: string): Promise<void> {
  const select = d.querySelector('[data-campo="servico"]') as HTMLSelectElement;
  select.value = valor;
  select.dispatchEvent(new Event('change', { bubbles: true }));
  await estabilizar(t.fixture, 3);
}

async function escolherHora(t: Tela, d: HTMLElement, hora: string): Promise<void> {
  digitar(d.querySelector('[data-campo="hora"]'), hora);
  await estabilizar(t.fixture, 4);
}

describe('Agenda: marcar (CAG3.2, CAG3.8, CAG3.9)', () => {
  it('contato novo com serviço "Qualquer um": mostra as sugestões do motor, a prévia e grava com o telefone normalizado e o horário local', async () => {
    const t = await abrirAgenda({ eu: undefined });
    const d = await abrirMarcar(t);
    await clicar(t, '[data-contato="novo"]', d);
    digitar(d.querySelector('[data-campo="nome"]'), 'Ana Souza');
    digitar(d.querySelector('[data-campo="telefone"]'), '42999998888');
    expect((d.querySelector('[data-campo="telefone"]') as HTMLInputElement).value).toBe('(42) 99999-8888');
    await escolherServico(t, d, '10');

    const h = t.http.expectOne((r) => r.url === `${BASE}/horarios`);
    expect(h.request.params.get('servico_id')).toBe('10');
    expect(h.request.params.get('data')).toBe('2026-12-10');
    expect(h.request.params.has('recurso_id')).toBe(false);
    h.flush([sugestao('08:00'), sugestao('08:30')]);
    await estabilizar(t.fixture, 3);
    expect(d.querySelectorAll('[data-sugestao]').length).toBe(2);

    await clicar(t, '[data-sugestao][data-hora="08:00"]', d);
    const previa = pedido(t.http, 'POST', '/compromissos/previa');
    expect(previa.request.body.inicio).toBe('2026-12-10T08:00');
    previa.flush({ ...PREVIA_LIVRE, fim: '2026-12-10T09:00:00-04:00' });
    await estabilizar(t.fixture, 3);

    await clicar(t, '[data-marcar]', d);
    const post = pedido(t.http, 'POST', '/compromissos');
    // O que vai ao servidor é a hora de parede da agenda (sem Z e sem deslocamento): o servidor converte (grava 12:00Z)
    expect(post.request.body).toEqual({
      servico_id: 10,
      inicio: '2026-12-10T08:00',
      recursos: {},
      contato: { nome: 'Ana Souza', telefone: '5542999998888' },
      observacao: '',
      encaixe: false,
    });
    post.flush(comp({ id: 5 }), { status: 201, statusText: 'Created' });
    await estabilizar(t.fixture, 4);
    expect(dialogo()).toBeNull();
    // Releu o período
    expect(t.http.match((r) => r.url === `${BASE}/compromissos` && r.method === 'GET').length).toBe(1);
  });

  it('escolher quem atende manda o id no tipo certo e pede as sugestões dessa pessoa', async () => {
    const t = await abrirAgenda({ eu: undefined });
    const d = await abrirMarcar(t);
    await clicar(t, '[data-contato="novo"]', d);
    digitar(d.querySelector('[data-campo="nome"]'), 'Ana');
    await escolherServico(t, d, '10');
    t.http.expectOne((r) => r.url === `${BASE}/horarios`).flush([]);
    const quem = d.querySelector('[data-campo="quem"]') as HTMLSelectElement;
    quem.value = '2';
    quem.dispatchEvent(new Event('change', { bubbles: true }));
    await estabilizar(t.fixture, 3);
    expect(t.http.expectOne((r) => r.url === `${BASE}/horarios`).request.params.get('recurso_id')).toBe('2');
    await escolherHora(t, d, '10:05');
    const previa = pedido(t.http, 'POST', '/compromissos/previa');
    expect(previa.request.body.recursos).toEqual({ profissional: 2 });
    expect(previa.request.body.inicio).toBe('2026-12-10T10:05');
  });

  it('aviso na prévia ("Fora do horário da agenda"): o botão vira "Marcar mesmo assim" e marca sem encaixe', async () => {
    const t = await abrirAgenda({ eu: undefined });
    const d = await abrirMarcar(t);
    await clicar(t, '[data-contato="novo"]', d);
    digitar(d.querySelector('[data-campo="nome"]'), 'Ana');
    await escolherServico(t, d, '10');
    t.http.expectOne((r) => r.url === `${BASE}/horarios`).flush([]);
    await escolherHora(t, d, '20:00');
    pedido(t.http, 'POST', '/compromissos/previa').flush({ ...PREVIA_LIVRE, avisos: ['fora_do_expediente', 'em_bloqueio'] });
    await estabilizar(t.fixture, 3);
    expect(texto(d.querySelector('[data-previa]'))).toContain('Fora do horário da agenda');
    expect(texto(d.querySelector('[data-previa]'))).toContain('Horário bloqueado');
    expect(texto(d.querySelector('[data-marcar]'))).toBe('Marcar mesmo assim');
    expect(d.querySelector('[data-encaixar]')).toBeNull();
    await clicar(t, '[data-marcar]', d);
    expect(pedido(t.http, 'POST', '/compromissos').request.body.encaixe).toBe(false);
  });

  it('conflito: lista o que conflita, não oferece "Marcar" e só grava com "Encaixar mesmo assim" depois da confirmação (CAG3.2)', async () => {
    const t = await abrirAgenda({ eu: undefined });
    const d = await abrirMarcar(t);
    await clicar(t, '[data-contato="novo"]', d);
    digitar(d.querySelector('[data-campo="nome"]'), 'Ana');
    await escolherServico(t, d, '10');
    t.http.expectOne((r) => r.url === `${BASE}/horarios`).flush([]);
    await escolherHora(t, d, '15:00');
    pedido(t.http, 'POST', '/compromissos/previa').flush({
      ...PREVIA_LIVRE,
      conflitos: [{ compromisso_id: 9, inicio: '2026-12-10T15:00:00-04:00', fim: '2026-12-10T16:00:00-04:00', contato_nome: 'Bia', servico_nome: 'Limpeza de pele', recurso_nome: 'Carla' }],
    });
    await estabilizar(t.fixture, 3);
    expect(texto(d.querySelector('[data-conflitos]'))).toContain('15:00, Bia, Limpeza de pele, com Carla');
    expect(d.querySelector('[data-marcar]')).toBeNull();

    // Voltar na confirmação: nada grava
    t.confirmacao.resposta = false;
    await clicar(t, '[data-encaixar]', d);
    t.http.expectNone((r) => r.method === 'POST' && r.url === `${BASE}/compromissos`);
    expect(t.confirmacao.perguntas.at(-1)?.mensagem).toBe('Vai ficar mais de um atendimento no mesmo horário com Bia. Confirmar o encaixe?');

    t.confirmacao.resposta = true;
    await clicar(t, '[data-encaixar]', d);
    const post = pedido(t.http, 'POST', '/compromissos');
    expect(post.request.body.encaixe).toBe(true);
    post.flush(comp({ id: 6, encaixe: true }), { status: 201, statusText: 'Created' });
    await estabilizar(t.fixture, 3);
    expect(dialogo()).toBeNull();
  });

  it('o 409 do servidor (horário ocupado) traz os conflitos e as alternativas, e escolher uma alternativa troca o horário', async () => {
    const t = await abrirAgenda({ eu: undefined });
    const d = await abrirMarcar(t);
    await clicar(t, '[data-contato="novo"]', d);
    digitar(d.querySelector('[data-campo="nome"]'), 'Ana');
    await escolherServico(t, d, '10');
    t.http.expectOne((r) => r.url === `${BASE}/horarios`).flush([]);
    await escolherHora(t, d, '15:00');
    pedido(t.http, 'POST', '/compromissos/previa').flush(PREVIA_LIVRE);
    await estabilizar(t.fixture, 3);
    await clicar(t, '[data-marcar]', d);
    pedido(t.http, 'POST', '/compromissos').flush(
      {
        detail: 'Esse horário acabou de ser ocupado.',
        codigo: 'horario_ocupado',
        conflitos: [{ compromisso_id: 9, inicio: '2026-12-10T15:00:00-04:00', fim: '2026-12-10T16:00:00-04:00', contato_nome: 'Bia', servico_nome: null, recurso_nome: 'Carla' }],
        alternativas: [sugestao('16:00')],
      },
      { status: 409, statusText: 'Conflict' },
    );
    await estabilizar(t.fixture, 3);
    expect(dialogo()).toBeTruthy();
    expect(texto(d.querySelector('[data-erro="geral"]'))).toContain('Esse horário acabou de ser ocupado.');
    expect(d.querySelector('[data-conflito]')).toBeTruthy();
    expect(d.querySelector('[data-encaixar]')).toBeTruthy();
    expect(texto(d.querySelector('[data-alternativas-rotulo]'))).toBe('Horários livres perto');
    // as sugestões antigas saem de cena: só valem as alternativas do servidor
    expect(d.querySelector('[data-sugestoes], [data-sem-sugestoes]')).toBeNull();
    await clicar(t, '[data-alternativa]', d);
    expect((d.querySelector('[data-campo="hora"]') as HTMLInputElement).value).toBe('16:00');
  });

  it('contato da conversa: busca pela rota que já existe, grava conversa_id e o nome editável (CAG3.9)', async () => {
    const t = await abrirAgenda({ eu: undefined });
    const d = await abrirMarcar(t);
    digitar(d.querySelector('[data-campo="busca"]'), 'maria');
    await estabilizar(t.fixture, 4);
    const busca = t.http.expectOne((r) => r.url === '/api/atendimento/conversas');
    expect(busca.request.params.get('busca')).toBe('maria');
    busca.flush([{ conversa_id: 7, numero_id: 1, numero_apelido: 'Principal', jid: '5542999990000@s.whatsapp.net', nome: 'Maria Lima', estado: 'ia', bloqueado: false }]);
    await estabilizar(t.fixture, 3);
    await clicar(t, '[data-conversa-resultado]', d);
    expect((d.querySelector('[data-campo="nome"]') as HTMLInputElement).value).toBe('Maria Lima');
    // O nome pode ser trocado; o telefone não é pedido (o servidor lê da conversa)
    digitar(d.querySelector('[data-campo="nome"]'), 'Maria L.');
    expect(d.querySelector('[data-campo="telefone"]')).toBeNull();
    await escolherServico(t, d, '11');
    t.http.expectOne((r) => r.url === `${BASE}/horarios`).flush([]);
    await escolherHora(t, d, '11:00');
    pedido(t.http, 'POST', '/compromissos/previa').flush(PREVIA_LIVRE);
    await estabilizar(t.fixture, 3);
    await clicar(t, '[data-marcar]', d);
    const post = pedido(t.http, 'POST', '/compromissos');
    expect(post.request.body.contato).toEqual({ conversa_id: 7, nome: 'Maria L.' });
  });

  it('sem pode_abrir_conversa (sem atendimento_conversas ver) a busca some e só o contato novo fica', async () => {
    const t = await abrirAgenda({ eu: undefined, calendario: calendario({ pode_abrir_conversa: false }) });
    const d = await abrirMarcar(t);
    expect(d.querySelector('[data-campo="busca"]')).toBeNull();
    expect(d.querySelector('[data-contato]')).toBeNull();
    expect(d.querySelector('[data-campo="nome"]')).toBeTruthy();
  });

  it('compromisso livre exige título, duração e quem atende ("Qualquer um" não aparece) e manda duracao_min', async () => {
    const t = await abrirAgenda({ eu: undefined });
    const d = await abrirMarcar(t);
    await clicar(t, '[data-contato="novo"]', d);
    digitar(d.querySelector('[data-campo="nome"]'), 'Ana');
    await escolherServico(t, d, 'livre');
    const quem = d.querySelector('[data-campo="quem"]') as HTMLSelectElement;
    expect(Array.from(quem.options).map((o) => o.textContent?.trim())).toEqual(['Escolha quem atende', 'Carla', 'Davi']);
    expect(d.querySelector('[data-sugestoes]')).toBeNull();
    t.http.expectNone((r) => r.url === `${BASE}/horarios`);
    await escolherHora(t, d, '10:00');
    // Faltam título e quem atende: sem prévia e sem botão
    t.http.expectNone((r) => r.url === `${BASE}/compromissos/previa`);
    expect((d.querySelector('[data-marcar]') as HTMLButtonElement).disabled).toBe(true);
    digitar(d.querySelector('[data-campo="titulo"]'), 'Reunião com fornecedor');
    digitar(d.querySelector('[data-campo="duracao"]'), '45');
    quem.value = '1';
    quem.dispatchEvent(new Event('change', { bubbles: true }));
    await estabilizar(t.fixture, 4);
    const previa = pedido(t.http, 'POST', '/compromissos/previa');
    expect(previa.request.body).toMatchObject({ servico_id: null, titulo: 'Reunião com fornecedor', duracao_min: 45, recursos: { profissional: 1 } });
    previa.flush(PREVIA_LIVRE);
    await estabilizar(t.fixture, 3);
    await clicar(t, '[data-marcar]', d);
    expect(pedido(t.http, 'POST', '/compromissos').request.body.titulo).toBe('Reunião com fornecedor');
  });

  it('a observação vem com o aviso de saúde, e o nome vazio ou longo demais é recusado antes de chamar o servidor', async () => {
    const t = await abrirAgenda({ eu: undefined });
    const d = await abrirMarcar(t);
    expect(texto(d.querySelector('[data-aviso-saude]'))).toBe('Não escreva assunto de saúde aqui. Esta nota é só da equipe.');
    expect(d.querySelector('[data-campo="observacao"]')?.getAttribute('maxlength')).toBe('300');
    await clicar(t, '[data-contato="novo"]', d);
    expect(d.querySelector('[data-campo="nome"]')?.getAttribute('maxlength')).toBe('120');
    expect((d.querySelector('[data-marcar]') as HTMLButtonElement).disabled).toBe(true);
  });

  it('tocar num horário vazio da grade abre o diálogo com o dia, a hora e quem atende daquela célula', async () => {
    const t = await abrirAgenda({ eu: undefined, calendario: calendario({ recursos: [recursoCal(), recursoCal({ id: 2, nome: 'Davi', ordem: 1 })] }), bloqueios: [bloq()] });
    const coluna = t.el.querySelector('[data-coluna="r2"]') as HTMLElement;
    // Faixa 09:00 a 18:00 = 9 h; o clique no meio (4,5 h) cai em 13:30
    coluna.getBoundingClientRect = () => ({ top: 100, height: 900, left: 0, right: 0, bottom: 1000, width: 100, x: 0, y: 100, toJSON: () => ({}) });
    coluna.dispatchEvent(new MouseEvent('click', { bubbles: true, clientY: 550 }));
    await estabilizar(t.fixture, 3);
    const d = dialogo()!;
    expect((d.querySelector('[data-campo="hora"]') as HTMLInputElement).value).toBe('13:30');
    expect((d.querySelector('[data-campo="data"]') as HTMLInputElement).value).toBe('2026-12-10');
    // O serviço ainda não foi escolhido; ao escolher, quem atende já está marcado como Davi
    await escolherServico(t, d, '10');
    expect((d.querySelector('[data-campo="quem"]') as HTMLSelectElement).value).toBe('2');
  });
});
