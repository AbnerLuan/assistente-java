// QA da spec 32 (painel): Modo sombra com os atalhos no estado vazio (CA32.9) e a nota que não se perde
// (CA32.10). API simulada; dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Eu, Numero, ResumoSugestoes, Sugestao } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { Avisos } from '../shared/avisos';
import { SombraPage } from './sombra.page';
import { FILTRO_SOMBRA_VAZIO, SombraService } from './sombra.service';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento/sugestoes';

function sugestao(id: number, extra: Partial<Sugestao> = {}): Sugestao {
  return {
    id,
    conversa_id: 100 + id,
    numero_id: 2,
    numero_apelido: 'Loja Exemplo',
    nome_cliente: 'Ana Exemplo',
    telefone: '5511900000001',
    mensagens_cliente: ['Oi, quero saber do meu pedido'],
    acao: 'responder',
    mensagens: ['Olá! Já vejo isso para você.'],
    motivo: null,
    mensagem_cliente: null,
    erro: null,
    http_status: 200,
    duracao_ms: 1200,
    provedor: 'empresa',
    iniciado_em: '2026-10-16T14:30:00',
    concluido_em: '2026-10-16T14:30:01',
    resposta_atendente: null,
    avaliacao: null,
    avaliacao_nota: null,
    ...extra,
  } as Sugestao;
}

function resumo(): ResumoSugestoes {
  return {
    total: 1,
    avaliadas: 0,
    sem_avaliacao: 1,
    boa: 0,
    aceitavel: 0,
    ruim: 0,
    com_erro: 0,
    taxa_boa: null,
  } as unknown as ResumoSugestoes;
}

function numero(id: number, apelido: string): Numero {
  return {
    id,
    instancia: `atend-exemplo-${id}`,
    apelido,
    telefone: null,
    status: 'conectado',
    status_em: null,
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
  };
}

let http: HttpTestingController;

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

async function abrir(lista: Sugestao[]): Promise<ComponentFixture<SombraPage>> {
  const f = TestBed.createComponent(SombraPage);
  await bombear(f);
  http
    .match((x) => x.url === '/api/numeros')
    .forEach((x) => x.flush([numero(2, 'Loja Exemplo'), numero(3, 'Outra')]));
  http.expectOne((r) => r.method === 'GET' && r.url === BASE).flush(lista);
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/resumo`).flush(resumo());
  await bombear(f);
  return f;
}

function eu(permissoes: Record<string, string>): void {
  TestBed.inject(EuService).eu.set({
    tipo: 'usuario',
    id: 9,
    login: 'u',
    nome: 'U',
    trocar_senha: false,
    permissoes,
  } as unknown as Eu);
}

function estado(f: ComponentFixture<unknown>): HTMLElement {
  return el(f).querySelector<HTMLElement>('section[aria-label="Sugestões"] .otz-estado')!;
}

function acoes(f: ComponentFixture<unknown>): string[] {
  return Array.from(estado(f).querySelectorAll('button, a')).map(texto);
}

function campoNota(f: ComponentFixture<unknown>): HTMLInputElement {
  return el(f).querySelector<HTMLInputElement>('input[id$="-nota"]')!;
}

function digitar(i: HTMLInputElement, valor: string): void {
  i.value = valor;
  i.dispatchEvent(new Event('input'));
}

function enter(i: HTMLInputElement): KeyboardEvent {
  const e = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true });
  i.dispatchEvent(e);
  return e;
}

function tagNota(f: ComponentFixture<unknown>): HTMLElement | null {
  return el(f).querySelector('[data-nota-nao-gravada]');
}

function salvarNota(f: ComponentFixture<unknown>): HTMLButtonElement | null {
  return el(f).querySelector<HTMLButtonElement>('[data-acao="salvar-nota"]');
}

function apoio(f: ComponentFixture<unknown>): string {
  return texto(el(f).querySelector('p.sombra__apoio[id$="-nota-ajuda"]'));
}

function posts(): TestRequest[] {
  return http.match((r) => r.method === 'POST' && r.url.endsWith('/avaliacao'));
}

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(SombraService).filtro.set(FILTRO_SOMBRA_VAZIO);
  TestBed.inject(EuService).definirMaster();
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

const SOMBRA_EDITAR = { atendimento_sombra: 'editar' };

describe('Spec 32 CA32.9: atalhos no vazio da Sombra', () => {
  it('CA32_9_sem_filtro_com_numeros_leva_a_numeros_e_nao_oferece_configurar', async () => {
    eu({ ...SOMBRA_EDITAR, numeros: 'ver' });
    const f = await abrir([]);
    expect(texto(estado(f))).toContain('Nenhuma sugestão ainda');
    expect(acoes(f)).toEqual(['Ver os números']);
    expect(estado(f).querySelector('a')!.getAttribute('href')).toBe('/numeros');
    f.destroy();
  });

  it('CA32_9_sem_filtro_sem_a_funcao_numeros_fica_so_o_texto', async () => {
    eu({ ...SOMBRA_EDITAR, atendimento_conversas: 'ver', atendimento_config: 'ver' });
    const f = await abrir([]);
    expect(texto(estado(f))).toContain('Nenhuma sugestão ainda');
    expect(acoes(f)).toEqual([]);
    f.destroy();
  });

  it('CA32_9_com_numero_no_filtro_e_permissao_oferece_configurar_este_numero', async () => {
    eu({ ...SOMBRA_EDITAR, atendimento_conversas: 'ver', atendimento_config: 'ver' });
    TestBed.inject(SombraService).filtro.set({ ...FILTRO_SOMBRA_VAZIO, numeroId: 3 });
    const f = await abrir([]);
    expect(acoes(f)).toEqual(['Limpar filtros', 'Configurar este número']);
    const a = estado(f).querySelector('a')!;
    expect(a.getAttribute('href')).toBe('/numeros/3'); // Spec 38 (CA38.5): a página do número
    f.destroy();
  });

  it('CA32_9_com_bloqueios_no_lugar_de_config_tambem_oferece', async () => {
    eu({ ...SOMBRA_EDITAR, atendimento_conversas: 'ver', atendimento_bloqueios: 'ver' });
    TestBed.inject(SombraService).filtro.set({ ...FILTRO_SOMBRA_VAZIO, numeroId: 2 });
    const f = await abrir([]);
    expect(acoes(f)).toContain('Configurar este número');
    f.destroy();
  });

  for (const [nome, permissoes] of [
    ['sem_conversas', { ...SOMBRA_EDITAR, atendimento_config: 'editar' }],
    ['conversas_sem_config_nem_bloqueios', { ...SOMBRA_EDITAR, atendimento_conversas: 'editar' }],
    ['so_sombra', SOMBRA_EDITAR],
  ] as const) {
    it(`CA32_9_com_filtro_de_numero_${nome}_so_limpar_filtros`, async () => {
      eu(permissoes);
      TestBed.inject(SombraService).filtro.set({ ...FILTRO_SOMBRA_VAZIO, numeroId: 2 });
      const f = await abrir([]);
      expect(acoes(f)).toEqual(['Limpar filtros']);
      f.destroy();
    });
  }

  it('CA32_9_filtro_so_de_acao_nao_tem_numero_para_configurar', async () => {
    TestBed.inject(SombraService).filtro.set({ ...FILTRO_SOMBRA_VAZIO, acao: 'transferir' });
    const f = await abrir([]);
    expect(acoes(f)).toEqual(['Limpar filtros']);
    f.destroy();
  });

  it('CA32_9_master_com_filtro_de_numero_oferece_configurar', async () => {
    TestBed.inject(SombraService).filtro.set({ ...FILTRO_SOMBRA_VAZIO, numeroId: 2 });
    const f = await abrir([]);
    expect(acoes(f)).toEqual(['Limpar filtros', 'Configurar este número']);
    f.destroy();
  });

  it('CA32_9_com_sugestoes_na_lista_nao_aparece_nenhum_dos_dois', async () => {
    const f = await abrir([sugestao(1)]);
    expect(el(f).textContent).not.toContain('Ver os números');
    expect(el(f).textContent).not.toContain('Configurar este número');
    f.destroy();
  });
});

describe('Spec 32 CA32.10: nota da sombra', () => {
  it('CA32_10_avaliada_com_nota_alterada_mostra_tag_e_salvar_nota_e_o_clique_reenvia_a_avaliacao', async () => {
    const f = await abrir([sugestao(5, { avaliacao: 'boa', avaliacao_nota: 'ok' })]);
    expect(tagNota(f)).toBeNull();
    expect(salvarNota(f)).toBeNull();
    digitar(campoNota(f), 'ok, mas revisar o tom 🌸');
    await bombear(f);
    expect(texto(tagNota(f))).toBe('Nota não gravada');
    expect(tagNota(f)!.classList.contains('otz-tag--andamento')).toBe(true);
    expect(texto(salvarNota(f))).toBe('Salvar nota');
    expect(salvarNota(f)!.getAttribute('type')).toBe('button');
    salvarNota(f)!.click();
    await bombear(f);
    const [p] = posts();
    expect(p.request.url).toBe(`${BASE}/5/avaliacao`);
    expect(p.request.body).toEqual({ avaliacao: 'boa', nota: 'ok, mas revisar o tom 🌸' });
    expect(salvarNota(f)!.disabled).toBe(true);
    p.flush(sugestao(5, { avaliacao: 'boa', avaliacao_nota: 'ok, mas revisar o tom 🌸' }));
    await bombear(f);
    expect(tagNota(f)).toBeNull();
    expect(salvarNota(f)).toBeNull();
    expect(avisos()).toContain('sucesso|Nota gravada.');
    f.destroy();
  });

  it('CA32_10_enter_no_campo_faz_o_mesmo_e_o_segundo_enter_seguido_nao_grava_de_novo', async () => {
    const f = await abrir([sugestao(5, { avaliacao: 'ruim', avaliacao_nota: null })]);
    digitar(campoNota(f), 'faltou contexto');
    await bombear(f);
    const e1 = enter(campoNota(f));
    const e2 = enter(campoNota(f));
    await bombear(f);
    expect(e1.defaultPrevented).toBe(true);
    expect(e2.defaultPrevented).toBe(true);
    const enviados = posts();
    expect(enviados.length).toBe(1);
    expect(enviados[0].request.body).toEqual({ avaliacao: 'ruim', nota: 'faltou contexto' });
    enviados[0].flush(sugestao(5, { avaliacao: 'ruim', avaliacao_nota: 'faltou contexto' }));
    await bombear(f);
    // depois de gravada, Enter não reenvia
    enter(campoNota(f));
    await bombear(f);
    expect(posts().length).toBe(0);
    f.destroy();
  });

  it('CA32_10_sem_avaliacao_a_nota_digitada_pede_escolher_uma_e_nenhum_post_sai', async () => {
    const f = await abrir([sugestao(5)]);
    expect(apoio(f)).toBe('Gravada junto com a avaliação.');
    digitar(campoNota(f), 'minha nota');
    await bombear(f);
    // Spec 39 (D7): o texto de apoio sem avaliação mudou
    expect(apoio(f)).toBe('Avalie para salvar a nota');
    expect(texto(tagNota(f))).toBe('Nota não gravada');
    expect(salvarNota(f)).toBeNull();
    enter(campoNota(f));
    campoNota(f).dispatchEvent(new Event('blur'));
    campoNota(f).dispatchEvent(new Event('change'));
    await bombear(f);
    expect(posts().length).toBe(0);
    // apagando a nota, o texto de apoio volta
    digitar(campoNota(f), '   ');
    await bombear(f);
    expect(apoio(f)).toBe('Gravada junto com a avaliação.');
    expect(tagNota(f)).toBeNull();
    f.destroy();
  });

  it('CA32_10_o_clique_numa_avaliacao_com_nota_nova_manda_um_post_so_com_a_nota_mesmo_com_o_blur', async () => {
    // Spec 39 (D7): o blur com avaliação passou a gravar; ir para um botão de avaliação não conta como blur que grava
    const f = await abrir([sugestao(5, { avaliacao: 'boa', avaliacao_nota: 'ok' })]);
    digitar(campoNota(f), 'nota nova');
    await bombear(f);
    expect(posts().length).toBe(0);
    // o clique em outra avaliação tira o foco do campo: blur (indo para o botão) + clique = um POST só
    const aceitavel = Array.from(el(f).querySelectorAll<HTMLButtonElement>('.otz-segmentado__opcao')).find(
      (b) => texto(b) === 'Aceitável',
    )!;
    campoNota(f).dispatchEvent(new FocusEvent('blur', { relatedTarget: aceitavel }));
    aceitavel.click();
    await bombear(f);
    const enviados = posts();
    expect(enviados.length).toBe(1);
    expect(enviados[0].request.body).toEqual({ avaliacao: 'aceitavel', nota: 'nota nova' });
    enviados[0].flush(sugestao(5, { avaliacao: 'aceitavel', avaliacao_nota: 'nota nova' }));
    await bombear(f);
    expect(tagNota(f)).toBeNull();
    f.destroy();
  });

  it('CA32_10_nota_igual_a_gravada_mesmo_com_espacos_nas_pontas_nao_marca_nada', async () => {
    const f = await abrir([sugestao(5, { avaliacao: 'boa', avaliacao_nota: 'ok' })]);
    digitar(campoNota(f), '  ok  ');
    await bombear(f);
    expect(tagNota(f)).toBeNull();
    expect(salvarNota(f)).toBeNull();
    enter(campoNota(f));
    await bombear(f);
    expect(posts().length).toBe(0);
    f.destroy();
  });

  it('CA32_10_apagar_a_nota_gravada_e_uma_alteracao_e_manda_nota_null', async () => {
    const f = await abrir([sugestao(5, { avaliacao: 'boa', avaliacao_nota: 'ok' })]);
    digitar(campoNota(f), '');
    await bombear(f);
    expect(tagNota(f)).not.toBeNull();
    salvarNota(f)!.click();
    await bombear(f);
    const [p] = posts();
    expect(p.request.body).toEqual({ avaliacao: 'boa', nota: null });
    p.flush(sugestao(5, { avaliacao: 'boa', avaliacao_nota: null }));
    f.destroy();
  });

  it('CA32_10_nota_acima_de_1000_caracteres_nao_oferece_salvar_e_enter_nao_grava', async () => {
    const f = await abrir([sugestao(5, { avaliacao: 'boa', avaliacao_nota: 'ok' })]);
    digitar(campoNota(f), '😀'.repeat(1001));
    await bombear(f);
    expect(salvarNota(f)).toBeNull();
    expect(texto(document.getElementById('sugestao-5-nota-ajuda'))).toBe('A nota tem até 1000 caracteres.');
    enter(campoNota(f));
    await bombear(f);
    expect(posts().length).toBe(0);
    digitar(campoNota(f), '😀'.repeat(1000));
    await bombear(f);
    expect(salvarNota(f)).not.toBeNull();
    f.destroy();
  });

  it('CA32_10_erro_ao_gravar_mantem_a_tag_o_botao_livre_e_o_texto_digitado', async () => {
    const f = await abrir([sugestao(5, { avaliacao: 'boa', avaliacao_nota: 'ok' })]);
    digitar(campoNota(f), 'nova');
    await bombear(f);
    salvarNota(f)!.click();
    await bombear(f);
    posts()[0].flush({ detail: 'falhou' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(tagNota(f)).not.toBeNull();
    expect(salvarNota(f)!.disabled).toBe(false);
    expect(campoNota(f).value).toBe('nova');
    expect(avisos().some((a) => a.startsWith('erro|'))).toBe(true);
    f.destroy();
  });

  it('CA32_10_notas_de_duas_sugestoes_sao_independentes', async () => {
    const f = await abrir([
      sugestao(6, { avaliacao: 'boa', avaliacao_nota: 'a' }),
      sugestao(5, { avaliacao: 'ruim', avaliacao_nota: 'b' }),
    ]);
    const campos = Array.from(el(f).querySelectorAll<HTMLInputElement>('input[id$="-nota"]'));
    digitar(campos[0], 'alterada');
    await bombear(f);
    expect(el(f).querySelectorAll('[data-nota-nao-gravada]').length).toBe(1);
    salvarNota(f)!.click();
    await bombear(f);
    const [p] = posts();
    expect(p.request.url).toBe(`${BASE}/6/avaliacao`);
    expect(p.request.body).toEqual({ avaliacao: 'boa', nota: 'alterada' });
    p.flush(sugestao(6, { avaliacao: 'boa', avaliacao_nota: 'alterada' }));
    f.destroy();
  });

  it('CA32_10_so_leitura_nao_tem_campo_nem_salvar_nota', async () => {
    eu({ atendimento_sombra: 'ver', atendimento_conversas: 'ver' });
    const f = await abrir([sugestao(5, { avaliacao: 'boa', avaliacao_nota: 'ok' })]);
    expect(el(f).querySelector('input[id$="-nota"]')).toBeNull();
    expect(salvarNota(f)).toBeNull();
    expect(tagNota(f)).toBeNull();
    f.destroy();
  });
});
