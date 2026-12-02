// Spec AG2, CAG2.9 no front: "Mais opções" de um serviço grava e relê pausa, arrumação, quem faz, sala ou aparelho, "a IA pode marcar" e a nota.
import { abrir, clicar, configuracaoLigada, digitar, enviar, estabilizar, recurso, responder, servico, URL_CONFIG } from '../../test/ag2';

const DOIS = [recurso({ nome: 'Carla' }), recurso({ id: 2, nome: 'Bia', ordem: 1 })];
const SALA = recurso({ id: 7, tipo: 'sala', nome: 'Sala 1', ordem: 0 });

async function maisOpcoes(config = configuracaoLigada()): Promise<Awaited<ReturnType<typeof abrir>>> {
  const t = await abrir(config);
  await clicar(t, t.el.querySelector('[data-mais-opcoes]')!);
  return t;
}

describe('Agenda: serviço avançado (CAG2.9)', () => {
  it('grava todos os campos e a tela os relê', async () => {
    const t = await maisOpcoes(configuracaoLigada({ recursos: [...DOIS, SALA] }));
    digitar(t, '[data-campo="pausa_inicio_min"]', '10');
    digitar(t, '[data-campo="pausa_min"]', '20');
    digitar(t, '[data-campo="intervalo_depois_min"]', '15');
    // Quem faz: Bia; sala: Sala 1
    const caixas = (sel: string) => t.el.querySelectorAll<HTMLInputElement>(`${sel} input[type="checkbox"]`);
    await clicar(t, caixas('[data-quem-faz]')[1]);
    await clicar(t, caixas('[data-sala-necessaria]')[0]);
    await clicar(t, t.el.querySelector('[data-ia-pode-marcar]')!);
    digitar(t, '[data-campo="nota_para_ia"]', 'Só depois de avaliação');
    await estabilizar(t.fixture);
    await enviar(t);
    const r = await responder(t, 'PUT', '/api/cliente/agenda/servicos/10', servico({ id: 10 }));
    expect(r.request.body).toEqual({
      nome: 'Limpeza de pele',
      duracao_min: 60,
      pausa_inicio_min: 10,
      pausa_min: 20,
      intervalo_depois_min: 15,
      ia_pode_marcar: false,
      nota_para_ia: 'Só depois de avaliação',
      ativo: true,
      recurso_ids: [2, 7],
    });
    const gravado = servico({
      id: 10,
      pausa_inicio_min: 10,
      pausa_min: 20,
      intervalo_depois_min: 15,
      ia_pode_marcar: false,
      nota_para_ia: 'Só depois de avaliação',
      recurso_ids: [2, 7],
    });
    await responder(t, 'GET', URL_CONFIG, configuracaoLigada({ recursos: [...DOIS, SALA], servicos: [gravado] }));

    // Relê: abre "Mais opções" e os valores estão lá
    await clicar(t, t.el.querySelector('[data-mais-opcoes]')!);
    expect((t.el.querySelector('[data-campo="pausa_inicio_min"]') as HTMLInputElement).value).toBe('10');
    expect((t.el.querySelector('[data-campo="pausa_min"]') as HTMLInputElement).value).toBe('20');
    expect((t.el.querySelector('[data-campo="intervalo_depois_min"]') as HTMLInputElement).value).toBe('15');
    expect((t.el.querySelector('[data-ia-pode-marcar]') as HTMLInputElement).checked).toBe(false);
    expect((t.el.querySelector('[data-campo="nota_para_ia"]') as HTMLTextAreaElement).value).toBe('Só depois de avaliação');
    expect(Array.from(caixas('[data-quem-faz]')).map((c) => c.checked)).toEqual([false, true]);
    expect(Array.from(caixas('[data-sala-necessaria]')).map((c) => c.checked)).toEqual([true]);
  });

  it('"Quem faz" só aparece com mais de um profissional ativo', async () => {
    const um = await maisOpcoes();
    expect(um.el.querySelector('[data-quem-faz]')).toBeNull();
    um.fixture.destroy();
    const dois = await maisOpcoes(configuracaoLigada({ recursos: DOIS }));
    expect(dois.el.querySelector('[data-quem-faz]')).toBeTruthy();
    expect(dois.el.querySelector('[data-quem-faz]')?.textContent).toContain('Sem ninguém marcado, qualquer um pode fazer.');
  });

  it('um profissional desativado não conta para o "Quem faz"', async () => {
    const t = await maisOpcoes(configuracaoLigada({ recursos: [DOIS[0], { ...DOIS[1], ativo: false }] }));
    expect(t.el.querySelector('[data-quem-faz]')).toBeNull();
  });

  it('"Sala ou aparelho necessário" só aparece com sala ou aparelho ativo', async () => {
    const sem = await maisOpcoes();
    expect(sem.el.querySelector('[data-sala-necessaria]')).toBeNull();
    sem.fixture.destroy();
    const inativa = await maisOpcoes(configuracaoLigada({ recursos: [recurso(), { ...SALA, ativo: false }] }));
    expect(inativa.el.querySelector('[data-sala-necessaria]')).toBeNull();
    inativa.fixture.destroy();
    const com = await maisOpcoes(configuracaoLigada({ recursos: [recurso(), { ...SALA, tipo: 'equipamento', nome: 'Laser' }] }));
    expect(com.el.querySelector('[data-sala-necessaria]')?.textContent).toContain('Laser');
    expect(com.el.querySelector('[data-sala-necessaria]')?.textContent).toContain('um ou outro');
  });

  it('o "Mais opções" começa fechado, tem o exemplo da nota e o rótulo "Tempo de arrumação depois"', async () => {
    const t = await abrir(configuracaoLigada());
    expect(t.el.querySelector('[data-avancado]')).toBeNull();
    await clicar(t, t.el.querySelector('[data-mais-opcoes]')!);
    expect(t.el.textContent).toContain('Tempo de arrumação depois');
    expect(t.el.querySelector('[data-campo="nota_para_ia"]')?.getAttribute('placeholder')).toBe('Ex.: só depois de avaliação');
    expect(t.el.querySelector('[data-ia-pode-marcar]') && (t.el.querySelector('[data-ia-pode-marcar]') as HTMLInputElement).checked).toBe(true);
  });

  it('a duração tem a lista fixa e "Outra" (5 a 480)', async () => {
    const t = await abrir(configuracaoLigada());
    const select = t.el.querySelector('[data-campo="duracao_min"]') as HTMLSelectElement;
    const valores = Array.from(select.options).map((o) => o.value).filter((v) => v);
    expect(valores).toEqual(['15', '20', '30', '40', '45', '50', '60', '75', '90', '120', '150', '180', '240', 'outra']);
  });

  it('uma duração fora da lista abre o campo "Outra" com o valor gravado', async () => {
    const t = await abrir(configuracaoLigada({ servicos: [servico({ duracao_min: 35 })] }));
    expect((t.el.querySelector('[data-campo="duracao_outra"]') as HTMLInputElement).value).toBe('35');
  });
});

