// Spec AG9: a agenda ligada com a IA em "Não usar a agenda" (modo_ia desligada) avisa no calendário, no Início e em Configurar; ligar nesse estado
// pergunta se a IA já passa a marcar sozinha.
import { TestBed } from '@angular/core/testing';
import { AgendaNoInicio } from './agenda-no-inicio';
import { HojeNaAgenda } from './agenda.tipos';
import { abrirAgenda, calendario, limparJanelas, simularDialogo, BASE, estabilizar, eu, preparar, texto } from '../../test/ag3';
import { abrir as abrirConfig, clicar as clicarConfig, configuracaoLigada, responder, URL_CONFIG } from '../../test/ag2';

const AVISO = 'A agenda está ligada, mas a IA não usa: ela não oferece nem marca horários e passa os pedidos para a equipe.';
const URL_LIGAR = '/api/cliente/agenda/ligar';

let restaurar: () => void;
beforeEach(() => (restaurar = simularDialogo()));
afterEach(() => {
  limparJanelas();
  restaurar();
});

describe('Agenda ligada sem a IA: calendário (CAG9.1 a CAG9.3)', () => {
  it('CAG9.1: ativa e modo_ia desligada mostra o aviso novo e não o de desligada', async () => {
    const t = await abrirAgenda({ calendario: calendario({}, { ativa: true, modo_ia: 'desligada' }) });
    expect(texto(t.el.querySelector('[data-agenda-sem-ia]'))).toContain(AVISO);
    expect(t.el.querySelector('[data-agenda-desligada]')).toBeNull();
  });

  it('CAG9.2: com a IA marcando ou sugerindo, nenhum aviso; desligada, só o de desligada', async () => {
    for (const modo of ['marca', 'sugere'] as const) {
      const t = await abrirAgenda({ calendario: calendario({}, { ativa: true, modo_ia: modo }) });
      expect(t.el.querySelector('[data-agenda-sem-ia]')).toBeNull();
      expect(t.el.querySelector('[data-agenda-desligada]')).toBeNull();
    }
    const desligada = await abrirAgenda({ calendario: calendario({}, { ativa: false, modo_ia: 'desligada' }) });
    expect(desligada.el.querySelector('[data-agenda-desligada]')).toBeTruthy();
    expect(desligada.el.querySelector('[data-agenda-sem-ia]')).toBeNull();
  });

  it('CAG9.3: o link abre Configurar na aba IA e avisos; sem poder configurar, o aviso vem sem o link', async () => {
    const t = await abrirAgenda({ calendario: calendario({ pode_configurar: true }, { modo_ia: 'desligada' }) });
    const link = t.el.querySelector('[data-agenda-sem-ia] a');
    expect(texto(link)).toBe('Configurar › IA e avisos');
    expect(link?.getAttribute('href')).toBe('/cliente/agenda/configurar?etapa=ia');
    const sem = await abrirAgenda({ calendario: calendario({ pode_configurar: false }, { modo_ia: 'desligada' }) });
    expect(texto(sem.el.querySelector('[data-agenda-sem-ia]'))).toContain(AVISO);
    expect(sem.el.querySelector('[data-agenda-sem-ia] a')).toBeNull();
  });
});

function hoje(parte: Partial<HojeNaAgenda> = {}): HojeNaAgenda {
  return {
    data: '2026-12-10',
    ativa: true,
    modo_ia: 'marca',
    total: 1,
    confirmados: 0,
    sem_confirmacao: 1,
    pendentes: { total: 0, itens: [] },
    marcados_pela_ia_7_dias: 0,
    ...parte,
  };
}

async function abrirInicio(resposta: HojeNaAgenda) {
  const { http } = preparar({ eu: eu() });
  const fixture = TestBed.createComponent(AgendaNoInicio);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.match(`${BASE}/hoje`).forEach((p) => p.flush(resposta));
  await estabilizar(fixture, 3);
  return fixture.nativeElement as HTMLElement;
}

describe('Agenda ligada sem a IA: Início (CAG9.4)', () => {
  it('CAG9.4: o cartão de hoje avisa que a IA não marca; com a IA marcando, não', async () => {
    const el = await abrirInicio(hoje({ modo_ia: 'desligada' }));
    expect(texto(el.querySelector('[data-cartao="hoje"] [data-agenda-sem-ia]'))).toBe('A IA não marca horários nesta agenda.');
    const marca = await abrirInicio(hoje());
    expect(marca.querySelector('[data-agenda-sem-ia]')).toBeNull();
  });
});

describe('Agenda ligada sem a IA: Configurar (CAG9.3, CAG9.5, CAG9b.1 a CAG9b.4)', () => {
  it('aviso ao lado do interruptor com o botão que abre a aba IA e avisos; com a IA marcando, sem aviso', async () => {
    const t = await abrirConfig(configuracaoLigada({}, { modo_ia: 'desligada' }));
    expect(texto(t.el.querySelector('[data-agenda-sem-ia]'))).toContain(AVISO);
    await clicarConfig(t, '[data-agenda-sem-ia] [data-ir-para-ia]');
    expect(t.el.querySelector('[data-abas] [data-etapa="ia"]')?.getAttribute('aria-selected')).toBe('true');
    const marca = await abrirConfig(configuracaoLigada());
    expect(marca.el.querySelector('[data-agenda-sem-ia]')).toBeNull();
  });

  it('CAG9.5, CAG9b.1: ligar com a IA sem usar pergunta; "Ligar e deixar a IA marcar sozinha" grava modo_ia marca e liga', async () => {
    const t = await abrirConfig(configuracaoLigada({}, { ativa: false, modo_ia: 'desligada' }));
    const caixa = t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement;
    caixa.checked = true;
    caixa.dispatchEvent(new Event('change', { bubbles: true }));
    // CAG9b.1: liga primeiro; o modo da IA só é gravado depois que ligar deu certo
    await responder(t, 'POST', URL_LIGAR, { ativa: true, ligada_em: '2026-12-01T10:00:00-03:00' });
    const gravou = await responder(t, 'PUT', URL_CONFIG, configuracaoLigada({}, { ativa: true, modo_ia: 'marca' }));
    expect(gravou.request.body).toEqual({ modo_ia: 'marca' });
    const p = t.confirmacao.perguntas[0];
    expect(p.confirmar).toBe('Ligar e deixar a IA marcar sozinha');
    expect(p.cancelar).toBe('Só ligar');
    expect(caixa.checked).toBe(true);
    expect(t.el.querySelector('[data-agenda-sem-ia]')).toBeNull();
  });

  it('CAG9.5, CAG9b.4: "Só ligar" liga sem mudar o modo da IA, e o aviso continua', async () => {
    const t = await abrirConfig(configuracaoLigada({}, { ativa: false, modo_ia: 'desligada' }));
    t.confirmacao.resposta = false;
    const caixa = t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement;
    caixa.checked = true;
    caixa.dispatchEvent(new Event('change', { bubbles: true }));
    await responder(t, 'POST', URL_LIGAR, { ativa: true, ligada_em: '2026-12-01T10:00:00-03:00' });
    t.http.expectNone((r) => r.method === 'PUT');
    expect(caixa.checked).toBe(true);
    expect(texto(t.el.querySelector('[data-agenda-sem-ia]'))).toContain(AVISO);
  });

  it('CAG9b.2: se ligar falha, o modo da IA não é gravado e o interruptor volta', async () => {
    const t = await abrirConfig(configuracaoLigada({}, { ativa: false, modo_ia: 'desligada' }));
    const caixa = t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement;
    caixa.checked = true;
    caixa.dispatchEvent(new Event('change', { bubbles: true }));
    await responder(t, 'POST', URL_LIGAR, { detail: 'Para ligar, falta configurar os horários.' }, 422);
    t.http.expectNone((r) => r.method === 'PUT');
    expect(caixa.checked).toBe(false);
    expect(texto(t.el.querySelector('[data-erro="ligar"]'))).toBe('Para ligar, falta configurar os horários.');
  });

  it('CAG9b.3: se ligar dá certo e o modo falha, a agenda fica ligada, avisa o erro e o aviso de IA sem usar continua', async () => {
    const t = await abrirConfig(configuracaoLigada({}, { ativa: false, modo_ia: 'desligada' }));
    const caixa = t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement;
    caixa.checked = true;
    caixa.dispatchEvent(new Event('change', { bubbles: true }));
    await responder(t, 'POST', URL_LIGAR, { ativa: true, ligada_em: '2026-12-01T10:00:00-03:00' });
    await responder(t, 'PUT', URL_CONFIG, { detail: 'erro' }, 500);
    expect(caixa.checked).toBe(true);
    expect(texto(t.el.querySelector('[data-erro="ligar"]'))).toBe(
      'A agenda foi ligada, mas a IA continua sem marcar horários. Mude em IA e avisos.',
    );
    expect(texto(t.el.querySelector('[data-agenda-sem-ia]'))).toContain(AVISO);
  });

  it('CAG9b.4: ligar com a IA já marcando não pergunta nada', async () => {
    const t = await abrirConfig(configuracaoLigada({}, { ativa: false }));
    const caixa = t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement;
    caixa.checked = true;
    caixa.dispatchEvent(new Event('change', { bubbles: true }));
    await responder(t, 'POST', URL_LIGAR, { ativa: true, ligada_em: '2026-12-01T10:00:00-03:00' });
    t.http.expectNone((r) => r.method === 'PUT');
    expect(t.confirmacao.perguntas.length).toBe(0);
  });
});
