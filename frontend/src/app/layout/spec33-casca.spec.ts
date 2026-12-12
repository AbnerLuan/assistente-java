// QA da spec 33 (painel), casca: tag de números conectados no ATENDIMENTO (CA33.2) e menu "Conta" em
// tela estreita (CA33.3). Shell real, StatusService e AguardandoService falsos; matchMedia simulado.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { CadastrosAguardandoService } from '../equipe/cadastros-aguardando.service';
import { CadastrosAguardandoFalso } from '../test/cadastros-aguardando-falso';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Shell } from './shell';

@Component({ template: '<p>tela</p>' })
class Vazio {}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

class AguardandoFalso {
  readonly total = signal<number | null>(null);
  readonly temFila = signal(false);
  readonly acompanhar = vi.fn();
}

// matchMedia simulado: `estreita` decide se (max-width: 47.999rem) casa
interface Consulta {
  matches: boolean;
  media: string;
  addEventListener: (t: string, f: (e: { matches: boolean }) => void) => void;
  removeEventListener: (t: string, f: (e: { matches: boolean }) => void) => void;
}
let ouvintes: ((e: { matches: boolean }) => void)[];
let consultas: string[];
let original: typeof window.matchMedia | undefined;

function simularLargura(estreita: boolean): void {
  ouvintes = [];
  consultas = [];
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (media: string): Consulta => {
      consultas.push(media);
      return {
        matches: estreita,
        media,
        addEventListener: (_t, f) => ouvintes.push(f),
        removeEventListener: (_t, f) => {
          ouvintes = ouvintes.filter((o) => o !== f);
        },
      };
    },
  });
}

let falso: StatusFalso;
let http: HttpTestingController;

function status(perfil: string, extra: Partial<Status> = {}): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 3, autorizadas: 2, pendentes: 1 },
    ultima_mensagem_em: null,
    perfil,
    ...extra,
  } as Status;
}

function master(): Eu {
  return { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, permissoes: {} };
}
function usuario(permissoes: Eu['permissoes']): Eu {
  return { tipo: 'usuario', id: 7, login: 'maria.s', nome: 'Maria Souza', trocar_senha: false, permissoes };
}
const comoEu = (eu: Eu | null) => TestBed.inject(EuService).eu.set(eu);

beforeEach(() => {
  original = window.matchMedia;
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  falso = new StatusFalso();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: Vazio },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: AguardandoService, useValue: new AguardandoFalso() },
      { provide: CadastrosAguardandoService, useValue: new CadastrosAguardandoFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  // Spec T2: a equipe (master) no ATENDIMENTO lê a paleta da instalação; aqui não interessa
  http.match('/api/equipe/tema');
  // Spec H: a equipe (master) no ATENDIMENTO consulta as atualizações para o selo do menu
  http.match('/api/equipe/atualizacoes');
  // Spec U5, U24: o contador de "Esperando a equipe" (todos os clientes) também consulta
  http.match('/api/equipe/esperando');
  http.verify();
  localStorage.clear();
  if (original) Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: original });
  else delete (window as unknown as Record<string, unknown>)['matchMedia'];
});

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

async function abrir(s: Status, url = '/'): Promise<ComponentFixture<Shell>> {
  falso.status.set(s);
  await TestBed.inject(Router).navigateByUrl(url);
  const f = TestBed.createComponent(Shell);
  document.body.appendChild(f.nativeElement as HTMLElement);
  await estabilizar(f);
  return f;
}

const raiz = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const topo = (f: ComponentFixture<unknown>) => raiz(f).querySelector('header')!;
const txt = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const tagNumeros = (f: ComponentFixture<unknown>) => topo(f).querySelector<HTMLElement>('[data-topo="numeros"]');
const botaoConta = (f: ComponentFixture<unknown>) => topo(f).querySelector<HTMLButtonElement>('[data-conta-botao]');
const painel = (f: ComponentFixture<unknown>) => topo(f).querySelector<HTMLElement>('[data-conta-painel]');

afterEach(() => document.querySelectorAll('app-shell, header').forEach((e) => e.parentElement === document.body && e.remove()));

// ==========================================================================================
describe('CA33.2 topo do ATENDIMENTO: números conectados', () => {
  beforeEach(() => simularLargura(false));

  it('CA33_2_todos_conectados_e_link_para_numeros_com_a_funcao', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO', { numeros: { conectados: 3, ativos: 3 } }));
    const t = tagNumeros(f)!;
    expect(t.tagName).toBe('A');
    expect(t.getAttribute('href')).toBe('/numeros');
    expect(txt(t)).toBe('3 de 3 números conectados');
    expect(t.classList.contains('otz-tag--concluido')).toBe(true);
    expect(t.querySelector('i.pi.pi-mobile')).not.toBeNull();
    expect(topo(f).querySelector('[data-estado]')).toBeNull();
    expect(topo(f).querySelector('.pi-whatsapp')).toBeNull();
    expect(topo(f).querySelector('[data-topo="contagem"]')).toBeNull();
    expect(txt(topo(f))).not.toContain('autorizadas');
    f.destroy();
  });

  it('CA33_2_algum_fora_fica_erro', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO', { numeros: { conectados: 1, ativos: 3 } }));
    const t = tagNumeros(f)!;
    expect(txt(t)).toBe('1 de 3 números conectados');
    expect(t.classList.contains('otz-tag--erro')).toBe(true);
    expect(t.classList.contains('otz-tag--concluido')).toBe(false);
    f.destroy();
  });

  it('CA33_2_zero_conectados_de_dois_e_erro', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO', { numeros: { conectados: 0, ativos: 2 } }));
    expect(tagNumeros(f)!.classList.contains('otz-tag--erro')).toBe(true);
    f.destroy();
  });

  it('CA33_2_nenhum_ativo_e_neutra_com_texto_proprio_sem_dividir_por_zero', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO', { numeros: { conectados: 0, ativos: 0 } }));
    const t = tagNumeros(f)!;
    expect(txt(t)).toBe('Nenhum número ativo');
    expect(t.classList.contains('otz-tag--neutra')).toBe(true);
    expect(t.classList.contains('otz-tag--erro')).toBe(false);
    f.destroy();
  });

  // Spec X, lote 4 (CAX14.4): dois cadastrados, um desativado: nunca "1 de 1 números conectados"
  it.each([
    [{ conectados: 1, ativos: 1, desativados: 1 }, '1 conectado · 1 desativado'],
    [{ conectados: 1, ativos: 2, desativados: 1 }, '1 conectado · 1 desconectado · 1 desativado'],
    [{ conectados: 2, ativos: 2, desativados: 3 }, '2 conectados · 3 desativados'],
    [{ conectados: 0, ativos: 0, desativados: 2 }, 'Nenhum número ativo · 2 desativados'],
    [{ conectados: 1, ativos: 1, desativados: 0 }, '1 de 1 número conectado'],
    [{ conectados: 1, ativos: 1 }, '1 de 1 número conectado'],
  ])('CAX14_4_topo_com_desativados_%j', async (numeros, esperado) => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO', { numeros }));
    expect(txt(tagNumeros(f))).toBe(esperado);
    f.destroy();
  });

  it('CAX14_4_com_desativado_e_tudo_conectado_continua_verde_e_com_ativo_fora_fica_erro', async () => {
    comoEu(master());
    let f = await abrir(status('ATENDIMENTO', { numeros: { conectados: 1, ativos: 1, desativados: 1 } }));
    expect(tagNumeros(f)!.classList.contains('otz-tag--concluido')).toBe(true);
    f.destroy();
    f = await abrir(status('ATENDIMENTO', { numeros: { conectados: 1, ativos: 2, desativados: 1 } }));
    expect(tagNumeros(f)!.classList.contains('otz-tag--erro')).toBe(true);
    f.destroy();
  });

  it('CA33_2_sem_a_funcao_numeros_e_texto_e_nao_link', async () => {
    comoEu(usuario({ conversas: 'ver' }));
    const f = await abrir(status('ATENDIMENTO', { numeros: { conectados: 2, ativos: 2 } }));
    const t = tagNumeros(f)!;
    expect(t.tagName).toBe('SPAN');
    expect(t.hasAttribute('href')).toBe(false);
    expect(txt(t)).toBe('2 de 2 números conectados');
    expect(topo(f).querySelector('a[href="/numeros"]')).toBeNull();
    f.destroy();
  });

  it('CA33_2_ajuda_topo_numeros_ao_lado_e_nao_a_do_whatsapp', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO', { numeros: { conectados: 1, ativos: 1 } }));
    const ajudas = Array.from(topo(f).querySelectorAll('app-ajuda'));
    expect(ajudas.length).toBeGreaterThan(0);
    expect(tagNumeros(f)!.parentElement!.querySelector('app-ajuda')).not.toBeNull();
    f.destroy();
  });

  it('CA33_2_atendimento_com_evolution_estado_nulo_(35b)_ainda_mostra_numeros', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO', { evolution: { estado: null }, numeros: { conectados: 1, ativos: 2 } }));
    expect(txt(tagNumeros(f))).toBe('1 de 2 números conectados');
    f.destroy();
  });

  it('CA33_2_atendimento_sem_o_campo_numeros_cai_no_topo_de_hoje', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO'));
    expect(tagNumeros(f)).toBeNull();
    expect(topo(f).querySelector('[data-estado="open"]')).not.toBeNull();
    expect(txt(topo(f).querySelector('[data-topo="contagem"]'))).toContain('2 autorizadas · 1 pendente');
    f.destroy();
  });

  it('CA33_2_atendimento_sem_o_campo_e_estado_nulo_nao_quebra_e_sem_tag', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO', { evolution: { estado: null } }));
    expect(tagNumeros(f)).toBeNull();
    expect(topo(f).querySelector('[data-estado]')).toBeNull();
    f.destroy();
  });

  it('CA33_2_pessoal_e_o_de_hoje_mesmo_com_numeros_no_status', async () => {
    comoEu(master());
    const f = await abrir(status('PESSOAL', { numeros: { conectados: 1, ativos: 1 } }));
    expect(tagNumeros(f)).toBeNull();
    expect(topo(f).querySelector('[data-estado="open"]')).not.toBeNull();
    expect(txt(topo(f).querySelector('[data-topo="contagem"]'))).toContain('2 autorizadas · 1 pendente');
    f.destroy();
  });

  it('CA33_2_pessoal_sem_numeros_e_o_de_hoje', async () => {
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    expect(tagNumeros(f)).toBeNull();
    expect(topo(f).querySelector('[data-estado="open"]')).not.toBeNull();
    f.destroy();
  });

  it('CA33_2_a_tag_acompanha_o_status_quando_ele_muda', async () => {
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO', { numeros: { conectados: 1, ativos: 2 } }));
    falso.status.set(status('ATENDIMENTO', { numeros: { conectados: 2, ativos: 2 } }));
    await estabilizar(f);
    expect(txt(tagNumeros(f))).toBe('2 de 2 números conectados');
    expect(tagNumeros(f)!.classList.contains('otz-tag--concluido')).toBe(true);
    f.destroy();
  });
});

// ==========================================================================================
describe('CA33.3 menu "Conta" em tela estreita', () => {
  it('CA33_3_usa_a_media_query_de_47_999rem', async () => {
    simularLargura(true);
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    expect(consultas).toContain('(max-width: 47.999rem)');
    f.destroy();
  });

  it('CA33_3_estreita_pessoal_sem_contagem_sem_grupo_admin_e_com_botao_conta_acessivel', async () => {
    simularLargura(true);
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    expect(topo(f).querySelector('[data-topo="contagem"]')).toBeNull();
    expect(txt(topo(f))).not.toContain('autorizadas');
    expect(topo(f).querySelector('nav[aria-label="Administração do painel"]')).toBeNull();
    // fechado: sem links nem sair no topo
    expect(topo(f).querySelector('[data-sair]')).toBeNull();
    const b = botaoConta(f)!;
    expect(b.classList.contains('otz-botao')).toBe(true);
    expect(b.classList.contains('otz-botao--secundario')).toBe(true);
    expect(b.querySelector('i.pi.pi-user')).not.toBeNull();
    expect(b.getAttribute('aria-haspopup')).toBe('true');
    expect(b.getAttribute('aria-expanded')).toBe('false');
    expect(b.getAttribute('aria-controls')).toBe('shell-conta-painel');
    expect(painel(f)).toBeNull();
    f.destroy();
  });

  it('CA33_3_master_abre_com_usuarios_auditoria_logs_e_sessao_nessa_ordem', async () => {
    simularLargura(true);
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    botaoConta(f)!.click();
    await estabilizar(f);
    expect(botaoConta(f)!.getAttribute('aria-expanded')).toBe('true');
    const p = painel(f)!;
    expect(p.id).toBe(botaoConta(f)!.getAttribute('aria-controls'));
    expect(Array.from(p.querySelectorAll('a')).map((a) => a.getAttribute('href'))).toEqual([
      '/usuarios',
      '/auditoria',
      '/logs',
    ]);
    expect(txt(p.querySelector('[data-quem]'))).toContain('Administrador');
    expect(p.querySelector('[data-sair]')).not.toBeNull();
    expect(p.querySelector('a[href="/senha"]')).toBeNull(); // master não troca senha
    f.destroy();
  });

  it('CAT2_9_master_no_atendimento_ve_os_itens_da_equipe_e_cores_do_painel_no_menu_conta', async () => {
    simularLargura(true);
    comoEu(master());
    // Spec U3: Clientes só com a chave do suporte ligada
    const f = await abrir(status('ATENDIMENTO', { numeros: { conectados: 1, ativos: 1 }, recursos: { suporte: true } }));
    botaoConta(f)!.click();
    await estabilizar(f);
    const hrefs = Array.from(painel(f)!.querySelectorAll('a')).map((a) => a.getAttribute('href'));
    expect(hrefs).toContain('/equipe/cores');
    expect(hrefs).toContain('/equipe/clientes');
    expect(hrefs).toContain('/equipe/cadastros');
    expect(txt(painel(f)!.querySelector('a[href="/equipe/cores"]'))).toContain('Cores do painel');
    f.destroy();
  });

  it('CAT2_9_no_pessoal_o_menu_conta_nao_tem_cores_do_painel', async () => {
    simularLargura(true);
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    botaoConta(f)!.click();
    await estabilizar(f);
    expect(painel(f)!.querySelector('a[href="/equipe/cores"]')).toBeNull();
    f.destroy();
  });

  it('CA33_3_usuario_com_logs_ve_so_logs_login_trocar_senha_e_sair', async () => {
    simularLargura(true);
    comoEu(usuario({ logs: 'ver' }));
    const f = await abrir(status('PESSOAL'));
    botaoConta(f)!.click();
    await estabilizar(f);
    const p = painel(f)!;
    expect(Array.from(p.querySelectorAll('a')).map((a) => a.getAttribute('href'))).toEqual(['/logs', '/senha']);
    expect(txt(p.querySelector('[data-quem]'))).toContain('Maria Souza');
    expect(txt(p.querySelector('[data-login]'))).toBe('maria.s');
    expect(p.querySelector('[data-sair]')).not.toBeNull();
    f.destroy();
  });

  it('CA33_3_usuario_sem_logs_nao_ve_nenhum_item_de_administracao', async () => {
    simularLargura(true);
    comoEu(usuario({ numeros: 'ver' }));
    const f = await abrir(status('PESSOAL'));
    botaoConta(f)!.click();
    await estabilizar(f);
    const p = painel(f)!;
    expect(Array.from(p.querySelectorAll('a')).map((a) => a.getAttribute('href'))).toEqual(['/senha']);
    expect(p.querySelector('a[href="/logs"], a[href="/usuarios"], a[href="/auditoria"]')).toBeNull();
    f.destroy();
  });

  it('CA33_3_sem_eu_carregado_o_menu_nao_mostra_itens_de_administracao', async () => {
    simularLargura(true);
    comoEu(null);
    const f = await abrir(status('PESSOAL'));
    botaoConta(f)!.click();
    await estabilizar(f);
    expect(painel(f)!.querySelector('a[href="/logs"], a[href="/usuarios"]')).toBeNull();
    f.destroy();
  });

  it('CA33_3_esc_fecha_e_devolve_o_foco_ao_botao', async () => {
    simularLargura(true);
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    botaoConta(f)!.click();
    await estabilizar(f);
    (painel(f)!.querySelector('a') as HTMLElement).focus();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await estabilizar(f);
    expect(painel(f)).toBeNull();
    expect(botaoConta(f)!.getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(botaoConta(f));
    f.destroy();
  });

  it('CA33_3_esc_com_o_menu_fechado_nao_rouba_o_foco', async () => {
    simularLargura(true);
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    const outro = document.createElement('input');
    document.body.appendChild(outro);
    outro.focus();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await estabilizar(f);
    expect(document.activeElement).toBe(outro);
    outro.remove();
    f.destroy();
  });

  it('CA33_3_clique_fora_fecha_e_dentro_do_painel_nao_fecha', async () => {
    simularLargura(true);
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    botaoConta(f)!.click();
    await estabilizar(f);
    // clique no nome (dentro do painel, sem link): continua aberto
    painel(f)!.querySelector<HTMLElement>('[data-quem]')!.click();
    await estabilizar(f);
    expect(painel(f)).not.toBeNull();
    // clique fora (num navegador o mousedown tira o foco do item que a spec 40 pôs em foco ao abrir)
    (document.activeElement as HTMLElement | null)?.blur();
    document.body.click();
    await estabilizar(f);
    expect(painel(f)).toBeNull();
    expect(botaoConta(f)!.getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(botaoConta(f));
    f.destroy();
  });

  it('CA33_3_clique_fora_em_outro_controle_nao_rouba_o_foco_dele', async () => {
    simularLargura(true);
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    botaoConta(f)!.click();
    await estabilizar(f);
    const outro = document.createElement('button');
    document.body.appendChild(outro);
    outro.focus();
    outro.click();
    await estabilizar(f);
    expect(painel(f)).toBeNull();
    expect(document.activeElement).toBe(outro);
    outro.remove();
    f.destroy();
  });

  it('CA33_3_clicar_no_botao_de_novo_fecha_sem_reabrir_pelo_clique_fora', async () => {
    simularLargura(true);
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    const b = botaoConta(f)!;
    b.click();
    await estabilizar(f);
    b.click();
    await estabilizar(f);
    expect(painel(f)).toBeNull();
    expect(b.getAttribute('aria-expanded')).toBe('false');
    f.destroy();
  });

  it('CA33_3_navegar_fecha_o_menu', async () => {
    simularLargura(true);
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    botaoConta(f)!.click();
    await estabilizar(f);
    await TestBed.inject(Router).navigateByUrl('/logs');
    await estabilizar(f);
    expect(painel(f)).toBeNull();
    f.destroy();
  });

  it('CA33_3_clicar_num_item_do_menu_fecha', async () => {
    simularLargura(true);
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    botaoConta(f)!.click();
    await estabilizar(f);
    painel(f)!.querySelector<HTMLAnchorElement>('a[href="/logs"]')!.click();
    await estabilizar(f);
    await f.whenStable();
    await estabilizar(f);
    expect(painel(f)).toBeNull();
    f.destroy();
  });

  it('CA33_3_ao_alargar_a_tela_o_menu_some_e_volta_o_topo_largo', async () => {
    simularLargura(true);
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    botaoConta(f)!.click();
    await estabilizar(f);
    ouvintes.forEach((o) => o({ matches: false }));
    await estabilizar(f);
    expect(botaoConta(f)).toBeNull();
    expect(painel(f)).toBeNull();
    expect(topo(f).querySelector('nav[aria-label="Administração do painel"]')).not.toBeNull();
    expect(topo(f).querySelector('[data-topo="contagem"]')).not.toBeNull();
    // e estreitando de novo o menu volta fechado
    ouvintes.forEach((o) => o({ matches: true }));
    await estabilizar(f);
    expect(botaoConta(f)!.getAttribute('aria-expanded')).toBe('false');
    f.destroy();
  });

  it('CA33_3_destruir_o_shell_remove_o_ouvinte_da_media_query', async () => {
    simularLargura(true);
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    expect(ouvintes.length).toBe(1);
    f.destroy();
    expect(ouvintes.length).toBe(0);
  });

  it('CA33_3_atendimento_estreito_mantem_a_tag_de_numeros_e_o_menu_conta', async () => {
    simularLargura(true);
    comoEu(master());
    const f = await abrir(status('ATENDIMENTO', { numeros: { conectados: 1, ativos: 2 } }));
    expect(txt(tagNumeros(f))).toBe('1 de 2 números conectados');
    expect(botaoConta(f)).not.toBeNull();
    f.destroy();
  });

  it('CA33_3_larga_tem_o_topo_de_hoje_e_nenhum_botao_conta', async () => {
    simularLargura(false);
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    expect(botaoConta(f)).toBeNull();
    expect(topo(f).querySelector('nav[aria-label="Administração do painel"]')).not.toBeNull();
    expect(topo(f).querySelector('[data-topo="contagem"]')).not.toBeNull();
    expect(topo(f).querySelector('[data-sair]')).not.toBeNull();
    f.destroy();
  });

  it('CA33_3_sem_matchMedia_no_ambiente_nao_quebra_e_fica_largo', async () => {
    delete (window as unknown as Record<string, unknown>)['matchMedia'];
    comoEu(master());
    const f = await abrir(status('PESSOAL'));
    expect(botaoConta(f)).toBeNull();
    expect(topo(f).querySelector('[data-sair]')).not.toBeNull();
    f.destroy();
  });
});
