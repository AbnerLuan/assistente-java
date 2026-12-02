// Spec AG2, achados do code review no front: o liga/desliga não descarta o rascunho, o tipo de recurso salvo não muda, a hora escondida não vira 422, o switch respeita o motivo e o tamanho conta letras.
import { abrir, clicar, configuracaoLigada, digitar, enviar, proxima, recurso, responder, URL_CONFIG } from '../../test/ag2';
import { validarNomeDaPessoa, validarServico } from './validacoes-da-agenda';

const URL_DESLIGAR = '/api/cliente/agenda/desligar';
const OK = { nome: 'Limpeza', duracao: 60, pausaInicio: null, pausa: null, intervaloDepois: 0, nota: '' };

describe('Agenda: achados da revisão', () => {
  it('desligar pelo topo não descarta o rascunho não salvo da aba aberta', async () => {
    const t = await abrir(configuracaoLigada(), { etapa: 'ia' });
    digitar(t, '#ag-ofertas', '2', 'change');
    await estabilizarTudo(t);
    const caixa = t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement;
    caixa.checked = false;
    caixa.dispatchEvent(new Event('change', { bubbles: true }));
    await responder(t, 'POST', URL_DESLIGAR, { ativa: false, ligada_em: '2026-12-01T10:00:00-03:00' });
    expect((t.el.querySelector('#ag-ofertas') as HTMLSelectElement).value).toBe('2');
    expect(caixa.checked).toBe(false);
    t.http.expectNone((r) => r.method === 'GET');
  });

  it('com a chave desligada e sem serviço, o switch fica desabilitado com o motivo', async () => {
    const t = await abrir(configuracaoLigada({ servicos: [] }, { ativa: false }));
    expect((t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement).disabled).toBe(true);
    expect(t.el.querySelector('[data-motivo-ligar]')?.textContent).toContain('Para ligar a agenda, cadastre pelo menos um serviço e um horário.');
    const pronta = await abrir(configuracaoLigada({}, { ativa: false }));
    expect((pronta.el.querySelector('[data-agenda-ligada]') as HTMLInputElement).disabled).toBe(false);
    expect(pronta.el.querySelector('[data-motivo-ligar]')).toBeNull();
  });

  it('o tipo de uma sala já salva fica desabilitado; o de uma linha nova, não', async () => {
    const t = await abrir(configuracaoLigada({ recursos: [recurso(), recurso({ id: 2, tipo: 'sala', nome: 'Sala 1', ordem: 1 })] }), { etapa: 'quem' });
    const tipo = t.el.querySelector('select[id^="ag-sala-tipo-"]') as HTMLSelectElement;
    expect(tipo.disabled).toBe(true);
    await clicar(t, '[data-adicionar-sala]');
    const selects = Array.from(t.el.querySelectorAll('select[id^="ag-sala-tipo-"]')) as HTMLSelectElement[];
    expect(selects.length).toBe(2);
    expect(selects[1].disabled).toBe(false);
  });

  it('com o aviso de confirmação desligado, a hora escondida não vai inválida ao servidor', async () => {
    const t = await abrir(configuracaoLigada(), { etapa: 'ia' });
    digitar(t, '#ag-confirmacao-hora', '99:99');
    const aviso = t.el.querySelector('[data-confirmacao]') as HTMLInputElement;
    aviso.checked = false;
    aviso.dispatchEvent(new Event('change', { bubbles: true }));
    await estabilizarTudo(t);
    await enviar(t);
    const req = await proxima(t, 'PUT', URL_CONFIG);
    expect(req.request.body.confirmacao_ativa).toBe(false);
    expect(req.request.body.confirmacao_hora).toBe('17:00');
    req.flush(configuracaoLigada());
  });

  it('o tamanho do nome e da nota conta letras (um emoji vale um), como o servidor', () => {
    expect(validarServico({ ...OK, nome: '😀'.repeat(80) })['nome']).toBeUndefined();
    expect(validarServico({ ...OK, nome: '😀'.repeat(81) })['nome']).toContain('até 80');
    expect(validarServico({ ...OK, nota: '😀'.repeat(200) })['nota_para_ia']).toBeUndefined();
    expect(validarServico({ ...OK, nota: '😀'.repeat(201) })['nota_para_ia']).toContain('até 200');
    expect(validarNomeDaPessoa('😀'.repeat(60))).toBeNull();
    expect(validarNomeDaPessoa('😀'.repeat(61))).toContain('até 60');
  });
});

async function estabilizarTudo(t: Awaited<ReturnType<typeof abrir>>): Promise<void> {
  await t.fixture.whenStable();
  t.fixture.detectChanges();
  await t.fixture.whenStable();
}
