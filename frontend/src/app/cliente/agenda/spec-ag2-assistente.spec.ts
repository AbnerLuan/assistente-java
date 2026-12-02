// Spec AG2, CAG2.1 no front: quem atende sozinha passa o assistente digitando só os serviços, e nenhum passo diz "recurso".
import { configuracao, abrir, clicar, digitar, enviar, passoAtual, recurso, responder, servico, tudoQueSeLe, URL_CONFIG } from '../../test/ag2';

describe('Agenda: assistente da primeira vez (CAG2.1)', () => {
  it('Só eu: passo 2 com dois serviços, passos 3 e 4 sem mexer, Ligar a agenda', async () => {
    const t = await abrir(configuracao());
    const palavras: string[] = [];

    // Passo 1: "Só eu" já marcado; Continuar sem digitar nada e sem chamar a API
    expect(passoAtual(t)).toBe('quem');
    expect((t.el.querySelector('[data-modo="so_eu"]') as HTMLInputElement).checked).toBe(true);
    expect(t.el.textContent).toContain('Se você atende sozinha, é só continuar.');
    palavras.push(tudoQueSeLe(t.el));
    await enviar(t);
    t.http.expectNone((r) => r.method !== 'GET');
    await responder(t, 'GET', URL_CONFIG, configuracao());

    // Passo 2: dois serviços (60 e 30 min)
    expect(passoAtual(t)).toBe('servicos');
    await clicar(t, '[data-adicionar-servico]');
    await clicar(t, '[data-adicionar-servico]');
    const nomes = Array.from(t.el.querySelectorAll<HTMLInputElement>('[data-campo="nome"]'));
    const duracoes = Array.from(t.el.querySelectorAll<HTMLSelectElement>('[data-campo="duracao_min"]'));
    digitar(t, nomes[0], 'Limpeza de pele');
    digitar(t, duracoes[0], '60', 'change');
    digitar(t, nomes[1], 'Design de sobrancelha');
    digitar(t, duracoes[1], '30', 'change');
    palavras.push(tudoQueSeLe(t.el));
    await enviar(t);
    const r1 = await responder(t, 'POST', '/api/cliente/agenda/servicos', servico({ id: 10 }), 201);
    expect(r1.request.body).toMatchObject({ nome: 'Limpeza de pele', duracao_min: 60, ativo: true, recurso_ids: [], ia_pode_marcar: true });
    const r2 = await responder(t, 'POST', '/api/cliente/agenda/servicos', servico({ id: 11, nome: 'Design de sobrancelha', duracao_min: 30 }), 201);
    expect(r2.request.body).toMatchObject({ nome: 'Design de sobrancelha', duracao_min: 30 });
    await responder(
      t,
      'GET',
      URL_CONFIG,
      configuracao({ servicos: [servico({ id: 10 }), servico({ id: 11, nome: 'Design de sobrancelha', duracao_min: 30 })] }),
    );

    // Passo 3: o horário do número já vem preenchido; Continuar sem mexer não grava nada
    expect(passoAtual(t)).toBe('horarios');
    expect(t.el.textContent).toContain('A IA continua respondendo fora deles.');
    expect((t.el.querySelector('[data-dia="seg"] input[type="checkbox"]') as HTMLInputElement).checked).toBe(true);
    palavras.push(tudoQueSeLe(t.el));
    await enviar(t);
    t.http.expectNone((r) => r.method !== 'GET');
    await responder(t, 'GET', URL_CONFIG, configuracao({ servicos: [servico({ id: 10 }), servico({ id: 11 })] }));

    // Passo 4: padrões do modelo; "Ligar a agenda" liga (a página relê e passa às abas)
    expect(passoAtual(t)).toBe('ia');
    expect((t.el.querySelector('[data-modo-ia="marca"]') as HTMLInputElement).checked).toBe(true);
    const ligar = t.el.querySelector('[data-ligar]') as HTMLButtonElement;
    expect(ligar.disabled).toBe(false);
    palavras.push(tudoQueSeLe(t.el));
    await enviar(t);
    await responder(t, 'POST', '/api/cliente/agenda/ligar', { ativa: true, ligada_em: '2026-12-01T10:00:00-03:00' });
    await responder(
      t,
      'GET',
      URL_CONFIG,
      configuracao({ servicos: [servico({ id: 10 }), servico({ id: 11 })] }, { ativa: true, ligada_em: '2026-12-01T10:00:00-03:00' }),
    );
    expect(t.el.querySelector('[data-abas]')).toBeTruthy();
    expect(t.el.querySelector('[data-passos]')).toBeNull();
    palavras.push(tudoQueSeLe(t.el));

    // Em nenhum passo, rótulo, mensagem, aria-label ou title aparece "recurso"
    for (const p of palavras) expect(p.toLowerCase()).not.toContain('recurso');
    t.http.verify();
  });

  it('o indicador de passos tem aria-current no passo atual e os feitos viram botões', async () => {
    const t = await abrir(configuracao({ servicos: [servico()] }));
    await enviar(t);
    await responder(t, 'GET', URL_CONFIG, configuracao({ servicos: [servico()] }));
    const atual = t.el.querySelector('[data-passos] [aria-current="step"]');
    expect(atual?.getAttribute('data-etapa')).toBe('servicos');
    expect(t.el.querySelectorAll('[data-passos] button').length).toBe(1);
  });

  it('um profissional que já tem nome não aparece com o nome do negócio', async () => {
    const t = await abrir(configuracao({ recursos: [recurso({ nome: 'Nome do negócio' })] }));
    expect(t.el.textContent).not.toContain('Nome do negócio');
  });
});
