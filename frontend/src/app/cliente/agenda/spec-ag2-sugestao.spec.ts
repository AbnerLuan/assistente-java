// Spec AG2, CAG2.6 no front: a sugestão nunca grava. Os nomes marcados viram linhas novas sem duração e só vão ao banco com a duração preenchida.
import { abrir, clicar, configuracaoLigada, digitar, enviar, responder, servico, URL_CONFIG } from '../../test/ag2';

const URL_SUGESTAO = '/api/cliente/agenda/servicos/sugestao';

async function pedir(t: Awaited<ReturnType<typeof abrir>>, corpo: object, status = 200): Promise<void> {
  await clicar(t, '[data-sugerir]');
  await responder(t, 'POST', URL_SUGESTAO, corpo, status);
}

describe('Agenda: sugestão de serviços (CAG2.6)', () => {
  it('os marcados viram linhas sem duração; Continuar fica bloqueado até preencher; só então grava', async () => {
    const t = await abrir(configuracaoLigada());
    await pedir(t, { nomes: ['Peeling', 'Massagem', 'Drenagem'], motivo: null });
    const caixas = t.el.querySelectorAll<HTMLInputElement>('[data-sugestao] input[type="checkbox"]');
    expect(caixas.length).toBe(3);
    expect(Array.from(caixas).every((c) => c.checked)).toBe(true);
    // desmarca "Massagem"
    caixas[1].checked = false;
    caixas[1].dispatchEvent(new Event('change', { bubbles: true }));
    await clicar(t, '[data-usar-sugestao]');

    const linhas = t.el.querySelectorAll('[data-servico]');
    expect(linhas.length).toBe(4);
    expect((linhas[2].querySelector('[data-campo="nome"]') as HTMLInputElement).value).toBe('Peeling');
    expect((linhas[3].querySelector('[data-campo="nome"]') as HTMLInputElement).value).toBe('Drenagem');
    expect((linhas[2].querySelector('[data-campo="duracao_min"]') as HTMLSelectElement).value).toBe('');
    // Nada foi gravado só por adicionar: nenhum POST/PUT em servicos
    t.http.expectNone((r) => r.method !== 'GET' && r.url !== URL_SUGESTAO);

    // Salvar sem duração: bloqueado, na linha certa
    await enviar(t);
    expect(t.el.querySelectorAll('[data-servico]')[2].textContent).toContain('Escolha quanto tempo dura.');
    t.http.expectNone((r) => r.method !== 'GET');

    // Com a duração: grava as duas linhas novas
    digitar(t, t.el.querySelectorAll('[data-servico]')[2].querySelector('[data-campo="duracao_min"]')!, '45', 'change');
    digitar(t, t.el.querySelectorAll('[data-servico]')[3].querySelector('[data-campo="duracao_min"]')!, '90', 'change');
    await enviar(t);
    const a = await responder(t, 'POST', '/api/cliente/agenda/servicos', servico({ id: 12, nome: 'Peeling', duracao_min: 45 }), 201);
    const b = await responder(t, 'POST', '/api/cliente/agenda/servicos', servico({ id: 13, nome: 'Drenagem', duracao_min: 90 }), 201);
    expect(a.request.body).toMatchObject({ nome: 'Peeling', duracao_min: 45 });
    expect(b.request.body).toMatchObject({ nome: 'Drenagem', duracao_min: 90 });
    await responder(t, 'GET', URL_CONFIG, configuracaoLigada());
  });

  it('sem a seção na base: some o botão e aparece a frase; nada é adicionado', async () => {
    const t = await abrir(configuracaoLigada());
    await pedir(t, { nomes: [], motivo: 'sem_servicos_na_base' });
    expect(t.el.querySelector('[data-sugerir]')).toBeNull();
    expect(t.el.querySelector('[data-sem-base]')?.textContent).toContain('A base da IA ainda não tem a seção Serviços e preços.');
    expect(t.el.querySelectorAll('[data-servico]').length).toBe(2);
  });

  it('429 e 503 mostram a mensagem do servidor, e o botão continua', async () => {
    const t = await abrir(configuracaoLigada());
    const limite = 'Você já pediu 5 sugestões na última hora. Digite os serviços ou tente mais tarde.';
    await pedir(t, { detail: limite }, 429);
    expect(t.el.querySelector('[data-erro="sugestao"]')?.textContent).toContain(limite);
    expect(t.el.querySelector('[data-sugerir]')).toBeTruthy();
    const falha = 'Não deu para sugerir agora. Digite os serviços ou tente de novo.';
    await pedir(t, { detail: falha }, 503);
    expect(t.el.querySelector('[data-erro="sugestao"]')?.textContent).toContain(falha);
    expect(t.el.querySelectorAll('[data-servico]').length).toBe(2);
  });

  it('lista vazia (nada novo) diz isso e não oferece adicionar', async () => {
    const t = await abrir(configuracaoLigada());
    await pedir(t, { nomes: [], motivo: null });
    expect(t.el.querySelector('[data-sugestao-vazia]')).toBeTruthy();
    expect(t.el.querySelector('[data-usar-sugestao]')).toBeNull();
  });
});
