// Spec 38, CA38.9: o Resumo lista "O que falta configurar" com link para a aba certa; com tudo configurado
// mostra "Tudo configurado". API simulada; dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { ConfigAtendimento, Numero, ResumoDoNumero } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { abrirPagina, cfg, configurarPagina, num, q, qa, resumo, texto, usuario } from '../../test/pagina-numero';

let http: ReturnType<typeof configurarPagina>['http'];

beforeEach(() => {
  ({ http } = configurarPagina());
});

afterEach(() => localStorage.clear());

const GRUPO = '120363000000000001@g.us';

async function resumoDe(config: Partial<ConfigAtendimento>, numero: Partial<Numero> = {}, r: Partial<ResumoDoNumero> = {}) {
  return abrirPagina(http, '/numeros/5', {
    numeros: [num(5, 'Loja Centro', numero)],
    configs: { 5: cfg({ numero_id: 5, ...config }) },
    resumos: [resumo(5, r)],
  });
}

const itens = (h: Awaited<ReturnType<typeof resumoDe>>) =>
  qa(h, '[data-faltando] li').map((li) => [li.getAttribute('data-item'), li.querySelector('a')?.getAttribute('href') ?? null]);

describe('CA38.9 Resumo: o que falta configurar', () => {
  it('CA38.9 tudo configurado: mostra "Tudo configurado" e nenhuma lista', async () => {
    const h = await resumoDe({ modo: 'so_fora_do_horario', grupo_interno_jid: GRUPO });
    expect(texto(q(h, '[data-tudo-configurado]'))).toBe('Tudo configurado');
    expect(q(h, '[data-faltando]')).toBeNull();
  });

  it('CA38.9 o estado completo traz conexão, recebendo mensagens, quem responde, horário, grupo, contagens e a resposta da IA', async () => {
    const h = await resumoDe(
      { modo: 'ia_primeiro', grupo_interno_jid: GRUPO },
      {},
      { horario: 'dentro', aguardando: 3, sugestoes_sem_avaliacao: 4, motivo: 'ia_primeiro' },
    );
    const valor = (k: string) => texto(q(h, `[data-resumo="${k}"]`));
    expect(valor('conexao')).toBe('Conectado');
    expect(valor('ativo')).toBe('Sim');
    expect(valor('modo')).toBe('IA primeiro');
    expect(valor('horario')).toBe('Aberto');
    expect(valor('grupo')).toBe('Configurado');
    expect(valor('aguardando')).toBe('3');
    expect(valor('sugestoes')).toBe('4');
    // U4: a frase da IA aparece uma vez por tela, no cartão do topo da página, não também aqui
    expect(q(h, '[data-resumo="ia"]')).toBeNull();
  });

  it('CA38.9 número desativado: o item aponta para a aba Conexão', async () => {
    const h = await resumoDe({ grupo_interno_jid: GRUPO }, { ativo: false });
    expect(itens(h)).toContainEqual(['ativo', '/numeros/5/conexao']);
    expect(q(h, '[data-tudo-configurado]')).toBeNull();
  });

  it('CA38.9 número desconectado, conectando ou sem verificação: o item aponta para a aba Conexão', async () => {
    for (const status of ['desconectado', 'conectando', 'desconhecido'] as const) {
      TestBed.resetTestingModule();
      ({ http } = configurarPagina());
      const h = await resumoDe({ grupo_interno_jid: GRUPO }, { status });
      expect(itens(h), status).toContainEqual(['conexao', '/numeros/5/conexao']);
    }
  });

  it('CA38.9 IA pausada: o item aponta para a aba Quem responde', async () => {
    const h = await resumoDe({ modo: 'desligado' });
    expect(itens(h)).toContainEqual(['modo', '/numeros/5/quem-responde']);
  });

  it('CA38.9 só fora do horário sem horário: o item aponta para a aba Horário', async () => {
    const h = await resumoDe({ modo: 'so_fora_do_horario', horario_json: '{}', grupo_interno_jid: GRUPO });
    expect(itens(h)).toContainEqual(['horario', '/numeros/5/horario']);
  });

  it('CA38.9 horário só com feriados continua faltando', async () => {
    const h = await resumoDe({
      modo: 'so_fora_do_horario',
      horario_json: JSON.stringify({ feriados: ['2026-12-25'] }),
      grupo_interno_jid: GRUPO,
    });
    expect(itens(h)).toContainEqual(['horario', '/numeros/5/horario']);
  });

  it('CA38.9 horário só importa quando o modo depende dele: em IA primeiro sem horário não cobra horário', async () => {
    const h = await resumoDe({ modo: 'ia_primeiro', horario_json: '{}', grupo_interno_jid: GRUPO });
    expect(itens(h).map((i) => i[0])).not.toContain('horario');
  });

  it('CA38.9 modos que transferem sem grupo: o item aponta para a aba Equipe', async () => {
    for (const modo of ['ia_primeiro', 'humano_primeiro', 'so_fora_do_horario'] as const) {
      TestBed.resetTestingModule();
      ({ http } = configurarPagina());
      const h = await resumoDe({ modo, grupo_interno_jid: null, horario_json: JSON.stringify({ seg: [['08:00', '18:00']] }) });
      expect(itens(h), modo).toContainEqual(['grupo', '/numeros/5/equipe']);
    }
  });

  it('CA38.9 IA pausada e Sombra não cobram grupo', async () => {
    for (const modo of ['desligado', 'sombra'] as const) {
      TestBed.resetTestingModule();
      ({ http } = configurarPagina());
      const h = await resumoDe({ modo, grupo_interno_jid: null });
      expect(itens(h).map((i) => i[0]), modo).not.toContain('grupo');
    }
  });

  it('CA38.9 IA não configurada no servidor: aparece sem link (só o administrador resolve), com texto por provedor', async () => {
    const h = await resumoDe({ modo: 'ia_primeiro', grupo_interno_jid: GRUPO, provedor_configurado: false, endpoint_configurado: false });
    expect(itens(h)).toContainEqual(['ia-servidor', null]);
    expect(texto(q(h, '[data-item="ia-servidor"]'))).toContain('A IA não está configurada');
    TestBed.resetTestingModule();
    ({ http } = configurarPagina());
    const n = await resumoDe({
      modo: 'ia_primeiro',
      grupo_interno_jid: GRUPO,
      provedor: 'nuvem',
      provedor_configurado: false,
      endpoint_configurado: false,
    });
    expect(texto(q(n, '[data-item="ia-servidor"]'))).toContain('A IA não está configurada');
  });

  it('CA38.9 vários itens ao mesmo tempo, cada um com o link da sua aba, sem repetir', async () => {
    const h = await resumoDe(
      { modo: 'so_fora_do_horario', horario_json: '{}', grupo_interno_jid: null, provedor_configurado: false, endpoint_configurado: false },
      { ativo: false, status: 'desconectado' },
    );
    const lista = itens(h);
    expect(lista.map((i) => i[0]).sort()).toEqual(['ativo', 'conexao', 'grupo', 'horario', 'ia-servidor']);
    expect(new Set(lista.map((i) => i[0])).size).toBe(lista.length);
    expect(q(h, '[data-tudo-configurado]')).toBeNull();
  });

  it('CA38.9 número de comandos: só conexão e ativo contam (não cobra modo, horário, grupo nem IA)', async () => {
    const h = await resumoDe(
      { papel: 'comandos', modo: 'desligado', grupo_interno_jid: null },
      {},
      { papel: 'comandos', motivo: 'comandos', ia_responde: false },
    );
    expect(texto(q(h, '[data-tudo-configurado]'))).toBe('Tudo configurado');
    expect(texto(q(h, '[data-resumo="modo"]'))).toBe('Número de comandos');
  });

  it('CA38.9 o link "Resolver" leva à aba e a aba abre', async () => {
    const h = await resumoDe({ modo: 'desligado' });
    q<HTMLAnchorElement>(h, '[data-item="modo"] a')!.click();
    await new Promise((r) => setTimeout(r, 0));
    h.detectChanges();
    expect(q(h, '#numero-aba-quem-responde')?.getAttribute('aria-selected')).toBe('true');
  });

  it('CA38.9 sem permissão da configuração (só Números): não afirma "Tudo configurado" sem saber o modo, o horário e o grupo', async () => {
    TestBed.inject(EuService).eu.set(usuario({ numeros: 'ver' }));
    const h = await abrirPagina(http, '/numeros/5', { numeros: [num(5, 'Loja Centro')] });
    expect(q(h, '[data-tudo-configurado]')).toBeNull();
  });

  it('CA38.9 enquanto nada carregou, o checklist diz "Carregando…" e não "Tudo configurado"', async () => {
    const { RouterTestingHarness } = await import('@angular/router/testing');
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/numeros/5');
    h.detectChanges();
    expect(q(h, '[data-tudo-configurado]')).toBeNull();
    expect(texto(q(h, '[aria-busy="true"]'))).toContain('Carregando');
  });
});
