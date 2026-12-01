// Spec AG2, CAG2.8 no front: "Só eu" e "Mais de um profissional", horário próprio por profissional, salas e aparelhos.
import { abrir, clicar, configuracao, configuracaoLigada, digitar, enviar, estabilizar, recurso, responder, URL_CONFIG } from '../../test/ag2';

const URL_RECURSOS = '/api/cliente/agenda/recursos';

async function abaQuem(config = configuracaoLigada()): Promise<Awaited<ReturnType<typeof abrir>>> {
  const t = await abrir(config);
  await clicar(t, '[data-abas] [data-etapa="quem"]');
  return t;
}

describe('Agenda: quem atende (CAG2.8)', () => {
  it('Mais de um profissional com Carla e Bia: o padrão é renomeado (mesmo id) e a Bia é criada com ordem 1', async () => {
    const t = await abaQuem();
    expect((t.el.querySelector('[data-modo="so_eu"]') as HTMLInputElement).checked).toBe(true);
    await clicar(t, '[data-modo="varios"]');
    const campos = t.el.querySelectorAll<HTMLInputElement>('[data-pessoa] input[type="text"]');
    expect(campos.length).toBe(2);
    // o nome do negócio nunca aparece
    expect(t.el.textContent).not.toContain('Negócio Exemplo');
    digitar(t, campos[0], 'Carla');
    digitar(t, campos[1], 'Bia');
    await enviar(t);
    const a = await responder(t, 'PUT', `${URL_RECURSOS}/1`, recurso({ id: 1, nome: 'Carla' }));
    expect(a.request.body).toEqual({ tipo: 'profissional', nome: 'Carla', ordem: 0, ativo: true });
    const b = await responder(t, 'POST', URL_RECURSOS, recurso({ id: 2, nome: 'Bia', ordem: 1 }), 201);
    expect(b.request.body).toEqual({ tipo: 'profissional', nome: 'Bia', ordem: 1, ativo: true });
    await responder(t, 'GET', URL_CONFIG, configuracaoLigada({ recursos: [recurso({ nome: 'Carla' }), recurso({ id: 2, nome: 'Bia', ordem: 1 })] }));
    t.http.verify();
  });

  it('nome vazio de quem atende marca o campo e não grava', async () => {
    const t = await abaQuem();
    await clicar(t, '[data-modo="varios"]');
    await enviar(t);
    const campo = t.el.querySelector('[data-pessoa] input[type="text"]') as HTMLInputElement;
    expect(campo.getAttribute('aria-invalid')).toBe('true');
    expect(t.el.querySelector('[data-pessoa]')?.textContent).toContain('Digite o nome.');
    t.http.expectNone((r) => r.method !== 'GET');
  });

  it('tirar a Bia da lista a desativa (nunca apaga)', async () => {
    const t = await abaQuem(configuracaoLigada({ recursos: [recurso({ nome: 'Carla' }), recurso({ id: 2, nome: 'Bia', ordem: 1 })] }));
    expect((t.el.querySelector('[data-modo="varios"]') as HTMLInputElement).checked).toBe(true);
    const remover = t.el.querySelectorAll<HTMLElement>('[data-remover-pessoa]');
    await clicar(t, remover[1]);
    await enviar(t);
    const r = await responder(t, 'PUT', `${URL_RECURSOS}/2`, recurso({ id: 2, nome: 'Bia', ordem: 1, ativo: false }));
    expect(r.request.body).toMatchObject({ ativo: false, nome: 'Bia' });
    await responder(t, 'GET', URL_CONFIG, configuracaoLigada());
    t.http.verify();
  });

  it('voltar para "Só eu" com vários ativos desativa todos menos o de menor ordem', async () => {
    const t = await abaQuem(
      configuracaoLigada({ recursos: [recurso({ nome: 'Carla' }), recurso({ id: 2, nome: 'Bia', ordem: 1 }), recurso({ id: 3, nome: 'Dani', ordem: 2 })] }),
    );
    await clicar(t, '[data-modo="so_eu"]');
    await enviar(t);
    await responder(t, 'PUT', `${URL_RECURSOS}/2`, recurso({ id: 2, ativo: false }));
    await responder(t, 'PUT', `${URL_RECURSOS}/3`, recurso({ id: 3, ativo: false }));
    await responder(t, 'GET', URL_CONFIG, configuracaoLigada());
    t.http.verify();
  });

  it('salas e aparelhos são criados com o tipo certo', async () => {
    const t = await abaQuem();
    await clicar(t, '[data-tem-salas]');
    expect(t.el.querySelectorAll('[data-sala]').length).toBe(1);
    await clicar(t, '[data-adicionar-sala]');
    const nomes = t.el.querySelectorAll<HTMLInputElement>('[data-sala] input[type="text"]');
    digitar(t, nomes[0], 'Sala 1');
    digitar(t, nomes[1], 'Laser');
    digitar(t, t.el.querySelectorAll('[data-sala] select')[1], 'equipamento', 'change');
    await enviar(t);
    const a = await responder(t, 'POST', URL_RECURSOS, recurso({ id: 5, tipo: 'sala', nome: 'Sala 1' }), 201);
    const b = await responder(t, 'POST', URL_RECURSOS, recurso({ id: 6, tipo: 'equipamento', nome: 'Laser', ordem: 1 }), 201);
    expect(a.request.body).toEqual({ tipo: 'sala', nome: 'Sala 1', ordem: 0, ativo: true });
    expect(b.request.body).toEqual({ tipo: 'equipamento', nome: 'Laser', ordem: 1, ativo: true });
    await responder(t, 'GET', URL_CONFIG, configuracaoLigada());
  });

  it('o rótulo é "Sala" e "Aparelho"; nunca "recurso"', async () => {
    const t = await abaQuem();
    await clicar(t, '[data-tem-salas]');
    const opcoes = Array.from(t.el.querySelectorAll('[data-sala] option')).map((o) => o.textContent?.trim());
    expect(opcoes).toEqual(['Sala', 'Aparelho']);
    expect(t.el.textContent?.toLowerCase()).not.toContain('recurso');
  });

  it('Horário próprio para a Bia (ter e qui, 09:00 às 17:00) grava o expediente dela; "Mesmo horário da agenda" grava nulo', async () => {
    const carla = recurso({ nome: 'Carla' });
    const bia = recurso({ id: 2, nome: 'Bia', ordem: 1 });
    const t = await abrir(configuracaoLigada({ recursos: [carla, bia] }));
    await clicar(t, '[data-abas] [data-etapa="horarios"]');
    expect(t.el.querySelectorAll('[data-profissional]').length).toBe(2);
    const blocoBia = () => t.el.querySelectorAll('[data-profissional]')[1];
    await clicar(t, blocoBia().querySelector('[data-horario="proprio"]')!);
    // começa do horário da agenda (seg a sex); fecha seg, qua e sex e ajusta ter e qui
    for (const dia of ['seg', 'qua', 'sex']) {
      const caixa = blocoBia().querySelector(`[data-dia="${dia}"] input[type="checkbox"]`) as HTMLInputElement;
      caixa.checked = false;
      caixa.dispatchEvent(new Event('change', { bubbles: true }));
      await estabilizar(t.fixture);
    }
    for (const dia of ['ter', 'qui']) {
      const horas = blocoBia().querySelectorAll<HTMLInputElement>(`[data-dia="${dia}"] input[type="time"]`);
      digitar(t, horas[0], '09:00');
      await estabilizar(t.fixture);
      digitar(t, blocoBia().querySelectorAll<HTMLInputElement>(`[data-dia="${dia}"] input[type="time"]`)[1], '17:00');
      await estabilizar(t.fixture);
    }
    await enviar(t);
    const r = await responder(t, 'PUT', `${URL_RECURSOS}/2`, bia);
    const exp = (r.request.body as { expediente: Record<string, string[][]> }).expediente;
    expect(exp['ter']).toEqual([['09:00', '17:00']]);
    expect(exp['qui']).toEqual([['09:00', '17:00']]);
    expect(exp['seg']).toEqual([]);
    expect(exp['sex']).toEqual([]);
    // a Carla não mudou: nenhuma outra chamada além da leitura
    await responder(t, 'GET', URL_CONFIG, configuracaoLigada({ recursos: [carla, { ...bia, expediente: exp as never }] }));

    // Volta para "Mesmo horário da agenda": grava nulo
    await clicar(t, t.el.querySelectorAll('[data-profissional]')[1].querySelector('[data-horario="agenda"]')!);
    await enviar(t);
    const r2 = await responder(t, 'PUT', `${URL_RECURSOS}/2`, bia);
    expect(r2.request.body).toEqual({ expediente: null });
    await responder(t, 'GET', URL_CONFIG, configuracaoLigada({ recursos: [carla, bia] }));
    t.http.verify();
  });

  it('com um profissional só, o passo Horários não mostra blocos por profissional', async () => {
    const t = await abrir(configuracao());
    expect(t.el.querySelectorAll('[data-profissional]').length).toBe(0);
  });
});
