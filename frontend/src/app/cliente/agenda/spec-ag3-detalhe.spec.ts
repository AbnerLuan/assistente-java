// Spec AG3, CAG3.10 no front: o detalhe mostra exatamente as `acoes` que o servidor mandou (a tela não recalcula a máquina de estados), cada ação chama a
// rota certa, a recusa 409 transicao_invalida aparece em português, e "Abrir a conversa" depende de conversa e permissão.
import { AcaoDoCompromisso, SituacaoDoCompromisso } from './agenda.tipos';
import { BASE, Tela, abrirAgenda, calendario, clicar, comp, dialogo, estabilizar, limparJanelas, pedido, simularDialogo, texto } from '../../test/ag3';

let restaurar: () => void;
beforeEach(() => (restaurar = simularDialogo()));
afterEach(() => {
  limparJanelas();
  restaurar();
});

async function abrirDetalhe(t: Tela, id = 1): Promise<HTMLElement> {
  await clicar(t, `[data-compromisso="${id}"]`, t.el);
  const d = dialogo()!;
  expect(d.querySelector('[data-dialogo="detalhe"]')).toBeTruthy();
  return d;
}

const acoesDe = (d: HTMLElement): string[] => Array.from(d.querySelectorAll('[data-acao]')).map((b) => b.getAttribute('data-acao')!);

// A tabela da DAG3.10, como o servidor a devolve em `acoes`
const TABELA: [SituacaoDoCompromisso, AcaoDoCompromisso[], string[]][] = [
  ['pendente', ['aprovar', 'mover', 'cancelar'], ['aprovar', 'mover', 'cancelar']],
  ['marcado', ['confirmar', 'mover', 'cancelar'], ['confirmar', 'mover', 'cancelar']],
  ['marcado', ['confirmar', 'atendido', 'falta', 'mover', 'cancelar'], ['confirmar', 'atendido', 'falta', 'mover', 'cancelar']],
  ['confirmado', ['mover', 'cancelar', 'atendido', 'falta'], ['atendido', 'falta', 'mover', 'cancelar']],
  ['atendido', ['falta'], ['falta']],
  ['faltou', ['atendido'], ['atendido']],
  ['cancelado', [], []],
];

describe('Agenda: detalhe do compromisso (CAG3.10)', () => {
  for (const [situacao, acoes, esperadas] of TABELA) {
    it(`situação ${situacao} com acoes [${acoes.join(', ')}]: só os botões ${esperadas.length ? esperadas.join(', ') : '(nenhum)'}`, async () => {
      const t = await abrirAgenda({ compromissos: [comp({ situacao, acoes })] });
      const d = await abrirDetalhe(t);
      expect(acoesDe(d)).toEqual(esperadas);
    });
  }

  it('mostra os dados: quando, contato, quem atende, situação, origem e a observação só da equipe', async () => {
    const t = await abrirAgenda({
      compromissos: [comp({ origem: 'ia', situacao: 'pendente', observacao: 'Prefere de manhã', contato: { nome: 'Ana', telefone: '5542999998888', conversa_id: null } })],
    });
    const d = await abrirDetalhe(t);
    expect(texto(d.querySelector('[data-quando]'))).toBe('10/12/2026, 15:00 a 16:00');
    expect(texto(d.querySelector('[data-contato]'))).toContain('Ana');
    expect(texto(d.querySelector('[data-contato]'))).toContain('(42) 99999-8888');
    expect(texto(d.querySelector('[data-quem]'))).toBe('Carla');
    expect(texto(d.querySelector('[data-situacao]'))).toBe('Pendente');
    expect(texto(d.querySelector('[data-origem]'))).toBe('IA');
    expect(texto(d.querySelector('[data-observacao]'))).toBe('Prefere de manhã');
  });

  it('cada ação chama a rota certa, relê o período e diz o que aconteceu', async () => {
    const rotas: [AcaoDoCompromisso, string, string][] = [
      ['aprovar', '/compromissos/1/aprovar', 'Horário aprovado.'],
      ['confirmar', '/compromissos/1/confirmar', 'Presença confirmada.'],
      ['atendido', '/compromissos/1/atendido', 'Marcado como atendido.'],
      ['falta', '/compromissos/1/falta', 'Marcado como falta.'],
    ];
    for (const [acao, rota, frase] of rotas) {
      const t = await abrirAgenda({ compromissos: [comp({ acoes: [acao] })] });
      const d = await abrirDetalhe(t);
      await clicar(t, `[data-acao="${acao}"]`, d);
      pedido(t.http, 'POST', rota).flush(comp());
      await estabilizar(t.fixture, 4);
      expect(dialogo(), acao).toBeNull();
      expect(texto(t.el.querySelector('[data-aviso-da-acao]')), acao).toBe(frase);
      expect(t.http.match((r) => r.url === `${BASE}/compromissos` && r.method === 'GET').length, acao).toBe(1);
    }
  });

  it('o 409 transicao_invalida (a tela estava velha) aparece em português e relê o período', async () => {
    const t = await abrirAgenda({ compromissos: [comp({ acoes: ['confirmar'] })] });
    const d = await abrirDetalhe(t);
    await clicar(t, '[data-acao="confirmar"]', d);
    pedido(t.http, 'POST', '/compromissos/1/confirmar').flush({ detail: 'Este horário já foi cancelado.', codigo: 'transicao_invalida' }, { status: 409, statusText: 'Conflict' });
    await estabilizar(t.fixture, 4);
    expect(texto(t.el.querySelector('[data-erro="acao"]'))).toBe('Este horário já foi cancelado.');
    expect(t.http.match((r) => r.url === `${BASE}/compromissos` && r.method === 'GET').length).toBe(1);
  });

  it('mover e cancelar abrem os diálogos próprios', async () => {
    const t = await abrirAgenda({ compromissos: [comp()] });
    let d = await abrirDetalhe(t);
    await clicar(t, '[data-acao="cancelar"]', d);
    expect(dialogo()!.querySelector('[data-dialogo="cancelar"]')).toBeTruthy();
    await clicar(t, '[data-voltar]', dialogo()!);
    d = await abrirDetalhe(t);
    await clicar(t, '[data-acao="mover"]', d);
    t.http.match((r) => r.url === `${BASE}/horarios`);
    expect(dialogo()!.querySelector('[data-dialogo="mover"]')).toBeTruthy();
  });

  it('"Abrir a conversa" só aparece com conversa e com permissão de ver conversas', async () => {
    const comConversa = comp({ contato: { nome: 'Ana', telefone: null, conversa_id: 7 } });
    let t = await abrirAgenda({ compromissos: [comConversa] });
    let d = await abrirDetalhe(t);
    const link = d.querySelector('[data-abrir-conversa]') as HTMLAnchorElement;
    expect(link.getAttribute('href')).toBe('/cliente/conversas/7');
    limparJanelas();
    t = await abrirAgenda({ compromissos: [comConversa], calendario: calendario({ pode_abrir_conversa: false }) });
    d = await abrirDetalhe(t);
    expect(d.querySelector('[data-abrir-conversa]')).toBeNull();
    limparJanelas();
    t = await abrirAgenda({ compromissos: [comp()] });
    d = await abrirDetalhe(t);
    expect(d.querySelector('[data-abrir-conversa]')).toBeNull();
  });
});
