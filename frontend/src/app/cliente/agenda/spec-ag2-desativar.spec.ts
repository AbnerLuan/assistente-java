// Spec AG2, CAG2.11 e CAG2.12 no front: desativar serviço ou profissional com compromissos futuros mostra a contagem antes e desativa sem recusa; o último profissional não sai.
import { abrir, clicar, configuracaoLigada, enviar, recurso, responder, servico, URL_CONFIG } from '../../test/ag2';

const URL_RECURSOS = '/api/cliente/agenda/recursos';

describe('Agenda: desativar com compromissos futuros (CAG2.11)', () => {
  it('serviço com 3 compromissos: a tela confirma com a contagem; confirmado, desativa só ao salvar', async () => {
    const t = await abrir(configuracaoLigada({ servicos: [servico({ compromissos_futuros: 3 })] }));
    await clicar(t, t.el.querySelector('[data-desativar]')!);
    expect(t.confirmacao.perguntas[0].mensagem).toBe(
      'Há 3 compromissos marcados com Limpeza de pele. Eles continuam marcados; só não serão oferecidos horários novos.',
    );
    expect(t.el.querySelector('[data-servico]')?.getAttribute('data-ativo')).toBe('false');
    // nada foi ao servidor ainda
    t.http.expectNone((r) => r.method !== 'GET');
    await enviar(t);
    const r = await responder(t, 'PUT', '/api/cliente/agenda/servicos/10', servico({ ativo: false }));
    expect(r.request.body).toMatchObject({ ativo: false });
    await responder(t, 'GET', URL_CONFIG, configuracaoLigada({ servicos: [servico({ ativo: false, compromissos_futuros: 3 })] }));
  });

  it('um compromisso usa o singular', async () => {
    const t = await abrir(configuracaoLigada({ servicos: [servico({ compromissos_futuros: 1 })] }));
    await clicar(t, t.el.querySelector('[data-desativar]')!);
    expect(t.confirmacao.perguntas[0].mensagem).toContain('Há 1 compromisso marcado com Limpeza de pele.');
  });

  it('recusar a confirmação deixa o serviço ativo', async () => {
    const t = await abrir(configuracaoLigada({ servicos: [servico({ compromissos_futuros: 3 })] }));
    t.confirmacao.resposta = false;
    await clicar(t, t.el.querySelector('[data-desativar]')!);
    expect(t.el.querySelector('[data-servico]')?.getAttribute('data-ativo')).toBe('true');
  });

  it('sem compromissos futuros não pergunta nada', async () => {
    const t = await abrir(configuracaoLigada());
    await clicar(t, t.el.querySelector('[data-desativar]')!);
    expect(t.confirmacao.perguntas.length).toBe(0);
    expect(t.el.querySelector('[data-servico]')?.getAttribute('data-ativo')).toBe('false');
  });

  it('um serviço desativado pode ser reativado antes de salvar', async () => {
    const t = await abrir(configuracaoLigada());
    await clicar(t, t.el.querySelector('[data-desativar]')!);
    await clicar(t, t.el.querySelector('[data-reativar]')!);
    expect(t.el.querySelector('[data-servico]')?.getAttribute('data-ativo')).toBe('true');
    // voltou ao que estava gravado: não há alteração a salvar
    await enviar(t);
    t.http.expectNone((r) => r.method !== 'GET');
  });

  it('profissional com 2 compromissos: a contagem aparece antes de desativar', async () => {
    const t = await abrir(configuracaoLigada({ recursos: [recurso({ nome: 'Carla' }), recurso({ id: 2, nome: 'Bia', ordem: 1, compromissos_futuros: 2 })] }));
    await clicar(t, '[data-abas] [data-etapa="quem"]');
    await clicar(t, t.el.querySelectorAll('[data-remover-pessoa]')[1]);
    await enviar(t);
    expect(t.confirmacao.perguntas[0].mensagem).toBe('Há 2 compromissos marcados com Bia. Eles continuam marcados; só não serão oferecidos horários novos.');
    await responder(t, 'PUT', `${URL_RECURSOS}/2`, recurso({ id: 2, ativo: false }));
    await responder(t, 'GET', URL_CONFIG, configuracaoLigada());
  });

  it('recusar a confirmação do profissional não grava nada', async () => {
    const t = await abrir(configuracaoLigada({ recursos: [recurso({ nome: 'Carla' }), recurso({ id: 2, nome: 'Bia', ordem: 1, compromissos_futuros: 2 })] }));
    await clicar(t, '[data-abas] [data-etapa="quem"]');
    t.confirmacao.resposta = false;
    await clicar(t, t.el.querySelectorAll('[data-remover-pessoa]')[1]);
    await enviar(t);
    t.http.expectNone((r) => r.method !== 'GET');
  });
});

describe('Agenda: o último profissional (CAG2.12)', () => {
  it('o 422 do servidor ao desativar o último aparece na tela, com a frase da regra', async () => {
    const t = await abrir(
      configuracaoLigada({ recursos: [recurso({ nome: 'Carla' }), recurso({ id: 2, nome: 'Bia', ordem: 1 })] }),
    );
    await clicar(t, '[data-abas] [data-etapa="quem"]');
    await clicar(t, '[data-modo="so_eu"]');
    await enviar(t);
    await responder(
      t,
      'PUT',
      `${URL_RECURSOS}/2`,
      { detail: [{ loc: ['body', 'ativo'], msg: 'A agenda precisa de pelo menos uma pessoa que atende.' }] },
      422,
    );
    expect(t.el.querySelector('[data-erro="gravar"]')?.textContent).toContain('A agenda precisa de pelo menos uma pessoa que atende.');
  });

  it('na lista de vários, não há como remover quando só resta uma pessoa', async () => {
    const t = await abrir(configuracaoLigada({ recursos: [recurso({ nome: 'Carla' }), recurso({ id: 2, nome: 'Bia', ordem: 1 })] }));
    await clicar(t, '[data-abas] [data-etapa="quem"]');
    await clicar(t, t.el.querySelectorAll('[data-remover-pessoa]')[1]);
    expect(t.el.querySelectorAll('[data-remover-pessoa]').length).toBe(0);
  });
});
