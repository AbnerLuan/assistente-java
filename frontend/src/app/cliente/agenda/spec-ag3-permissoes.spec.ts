// Spec AG3, CAG3.7 no front: quem tem `agenda` só ver não vê botões de ação (Marcar, Bloquear, ações da Lista e do detalhe, tocar na grade);
// a Recepção opera e não vê "Configurar"; Gestão e responsável veem "Configurar"; a agenda desligada avisa e continua operável.
import { Eu } from '../../core/api';
import { PAINEL_AG3, abrirAgenda, bloq, calendario, clicar, comp, dialogo, estabilizar, eu, limparJanelas, simularDialogo, texto } from '../../test/ag3';

let restaurar: () => void;
beforeEach(() => (restaurar = simularDialogo()));
afterEach(() => {
  limparJanelas();
  restaurar();
});

const SO_VER: Eu = eu({ agenda: 'ver', atendimento_conversas: 'ver' });
const RECEPCAO: Eu = eu({ agenda: 'editar', atendimento_conversas: 'editar', atendimento_envio: 'editar' });

describe('Agenda: permissões (CAG3.7)', () => {
  it('agenda só ver: lê tudo e não vê Marcar, Bloquear nem Configurar', async () => {
    const t = await abrirAgenda({ eu: SO_VER, calendario: calendario({ pode_configurar: false }), compromissos: [comp()] });
    expect(t.el.querySelector('[data-marcar]')).toBeNull();
    expect(t.el.querySelector('[data-bloquear]')).toBeNull();
    expect(t.el.querySelector('[data-configurar]')).toBeNull();
    expect(t.el.querySelector('[data-compromisso="1"]')).toBeTruthy();
  });

  it('agenda só ver: o bloqueio só se vê, sem botão nem pergunta de remover', async () => {
    const t = await abrirAgenda({ eu: SO_VER, bloqueios: [bloq({ id: 4, recurso_id: null, motivo: 'Feriado' })] });
    const faixas = t.el.querySelectorAll('[data-bloqueio="4"]');
    expect(faixas.length).toBeGreaterThan(0);
    faixas.forEach((f) => expect(f.tagName).not.toBe('BUTTON'));
    await clicar(t, faixas[0], t.el);
    expect(t.confirmacao.perguntas.length).toBe(0);
    t.http.expectNone((r) => r.method === 'DELETE');
  });

  it('agenda só ver: o detalhe mostra os dados sem nenhuma ação, e a Lista também', async () => {
    const t = await abrirAgenda({ eu: SO_VER, compromissos: [comp()] });
    await clicar(t, '[data-compromisso="1"]', t.el);
    expect(dialogo()!.querySelectorAll('[data-acao]').length).toBe(0);
    await clicar(t, '[data-fechar]', dialogo()!);
    await clicar(t, '[data-visao="lista"]', t.el);
    await estabilizar(t.fixture, 3);
    expect(t.el.querySelector('[data-lista]')).toBeTruthy();
    expect(t.el.querySelectorAll('[data-lista] [data-acao]').length).toBe(0);
  });

  it('agenda só ver: tocar num horário vazio da grade não abre o diálogo de marcar', async () => {
    const t = await abrirAgenda({ eu: SO_VER });
    const coluna = t.el.querySelector('[data-coluna="r1"]') as HTMLElement;
    coluna.getBoundingClientRect = () => ({ top: 0, height: 900, left: 0, right: 0, bottom: 900, width: 100, x: 0, y: 0, toJSON: () => ({}) });
    coluna.dispatchEvent(new MouseEvent('click', { bubbles: true, clientY: 300 }));
    await estabilizar(t.fixture, 3);
    expect(dialogo()).toBeNull();
  });

  it('Recepção: opera o calendário (Marcar, Bloquear) e não vê "Configurar" (pode_configurar falso)', async () => {
    const t = await abrirAgenda({ eu: RECEPCAO, calendario: calendario({ pode_configurar: false }) });
    expect(t.el.querySelector('[data-marcar]')).toBeTruthy();
    expect(t.el.querySelector('[data-bloquear]')).toBeTruthy();
    expect(t.el.querySelector('[data-configurar]')).toBeNull();
  });

  it('Gestão e responsável (pode_configurar) veem "Configurar", que leva à tela de configurar', async () => {
    const t = await abrirAgenda({ calendario: calendario({ pode_configurar: true }) });
    expect(t.el.querySelector('[data-configurar]')?.getAttribute('href')).toBe('/cliente/agenda/configurar');
  });

  it('"ver como" só leitura (equipe): sem botões de ação mesmo com a função', async () => {
    const t = await abrirAgenda({ painel: { ...PAINEL_AG3, ver_como: { modo: 'ver' } } });
    expect(t.el.querySelector('[data-marcar]')).toBeNull();
  });

  it('agenda desligada: a faixa avisa que a IA não marca e a equipe continua operando', async () => {
    const t = await abrirAgenda({ calendario: calendario({}, { ativa: false }) });
    expect(texto(t.el.querySelector('[data-agenda-desligada]'))).toBe('A agenda não está ligada: a IA não marca horários. O que você marcar aqui continua valendo.');
    expect(t.el.querySelector('[data-marcar]')).toBeTruthy();
    const ligada = await abrirAgenda({});
    expect(ligada.el.querySelector('[data-agenda-desligada]')).toBeNull();
  });
});
