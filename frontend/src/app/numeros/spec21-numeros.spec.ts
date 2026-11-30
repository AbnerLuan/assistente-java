// QA da spec 21 (painel): Números no design system do Otimiza (NumerosPage), nos dois perfis.
// CA21.1 (só otz-/pi/numeros__, host sem classe), CA21.11 (cabeçalho, tabela, tags de status,
// Principal, Inativo, milhar), CA21.12 (ações da linha em botões só-ícone sempre visíveis, Excluir com
// motivo, linha ocupada), CA21.13 (Desconectar e Excluir pela Confirmacao), CA21.17
// (estados, polling silencioso, nada de segredo no HTML), CA21.18 a CA21.20 (vocabulário neutro no
// PESSOAL e no ATENDIMENTO, ícones, só-ícone).
// Volta 1 (com a JanelaModal e a Confirmacao reais e showModal/close substituídos):
// destruir a página com o QR aberto fecha a janela, tira o host do body e nenhuma consulta ao /qr
// acontece depois; destruir com Desconectar/Excluir aberto não faz POST/DELETE; a opção origem devolve
// o foco ao Reconectar da linha.
// Ataques: status fora do contrato (inclusive nome de Object.prototype), conversas 0, 1 e 1240,
// principal com conversas, linha ocupada e clique em outra linha, duplo clique, só leitura, texto
// hostil no apelido, erro no meio do polling. API sempre simulada; dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Subject } from 'rxjs';
import { Eu, Numero, PerfilInstalacao, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Avisos } from '../shared/avisos';
import { TEXTOS, textoDe } from '../shared/ajuda/textos';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { JanelaModal } from '../atendimento/dialogo/janela-modal';
import { NovoNumeroDialog } from './novo-numero.dialog';
import { INTERVALO_LISTA_MS, NumerosPage } from './numeros.page';
import { NumerosService } from './numeros.service';
import { INTERVALO_QR_MS, QrDialog } from './qr.dialog';

@Component({ template: '' })
class Vazio {}

function numero(id: number, extra: Partial<Numero> = {}): Numero {
  return {
    id,
    instancia: `atend-exemplo-${id}`,
    apelido: `Número ${id}`,
    telefone: `55119000000${String(id).padStart(2, '0')}`,
    status: 'conectado',
    status_em: '2026-10-16T09:30:00',
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
    ...extra,
  };
}

const ANA = numero(1, { apelido: 'Ana Exemplo', instancia: 'atend-exemplo', principal: true, conversas: 1240 });
const BRUNO = numero(2, { apelido: 'Bruno Teste', status: 'conectando', ativo: false, telefone: null, status_em: null });
const CARLA = numero(3, { apelido: 'Carla Teste', status: 'desconectado', conversas: 1 });
const DAVI = numero(4, { apelido: 'Davi Teste', status: 'desconhecido' });
const EVA = numero(5, { apelido: 'Eva Teste', status: 'qrcode' as never });
const TODOS = [ANA, BRUNO, CARLA, DAVI, EVA];

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar = vi.fn();
}

class JanelasFalsas {
  readonly abertas: { componente: unknown; opcoes: Record<string, unknown>; fechar: Subject<unknown> }[] = [];
  abrir = vi.fn((componente: unknown, opcoes: Record<string, unknown> = {}) => {
    const fechar = new Subject<unknown>();
    this.abertas.push({ componente, opcoes, fechar });
    return fechar.asObservable();
  });
}

class ConfirmacaoFalsa {
  readonly perguntas: PerguntaConfirmacao[] = [];
  readonly respostas: Subject<boolean>[] = [];
  perguntar = vi.fn((p: PerguntaConfirmacao) => {
    this.perguntas.push(p);
    const s = new Subject<boolean>();
    this.respostas.push(s);
    return s.asObservable();
  });
  responder(sim: boolean): void {
    const s = this.respostas.at(-1)!;
    s.next(sim);
    s.complete();
  }
}

let http: HttpTestingController;
let statusFalso: StatusFalso;
let janelas: JanelasFalsas;
let confirmacao: ConfirmacaoFalsa;

function configurar(opcoes: { perfil?: PerfilInstalacao; reais?: boolean; eu?: Eu | 'master' } = {}): void {
  // Spec 38 (D6, D9): a lista com as ações na linha é a do PESSOAL; no ATENDIMENTO o painel de Números não tem
  // as ações (vão para a aba Conexão) e é coberto pelos testes spec38-*
  const { perfil = 'PESSOAL', reais = false, eu = 'master' } = opcoes;
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  statusFalso = new StatusFalso();
  statusFalso.status.set({
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  } as Status);
  janelas = new JanelasFalsas();
  confirmacao = new ConfirmacaoFalsa();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: statusFalso },
      ...(reais
        ? []
        : [
            { provide: JanelaModal, useValue: janelas },
            { provide: Confirmacao, useValue: confirmacao },
          ]),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  if (eu === 'master') TestBed.inject(EuService).definirMaster();
  else TestBed.inject(EuService).eu.set(eu);
  // O serviço é root: cada teste começa sem lista
  TestBed.inject(NumerosService).lista.set([]);
  TestBed.inject(NumerosService).erro.set(null);
}

function soVer(): Eu {
  return {
    tipo: 'usuario',
    id: 5,
    login: 'leitor',
    nome: 'Leitor',
    trocar_senha: false,
    permissoes: { numeros: 'ver' },
  } as Eu;
}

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

function pedidoLista(): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === '/api/numeros');
}

async function abrir(lista: unknown = TODOS): Promise<ComponentFixture<NumerosPage>> {
  const f = TestBed.createComponent(NumerosPage);
  await bombear(f);
  pedidoLista().flush(lista as Numero[]);
  await bombear(f);
  return f;
}

function linha(f: ComponentFixture<unknown>, id: number): HTMLElement {
  const l = el(f).querySelector<HTMLElement>(`tr[data-numero="${id}"]`);
  if (!l) throw new Error(`linha ${id} não está na tabela`);
  return l;
}

function celulas(f: ComponentFixture<unknown>, id: number): HTMLElement[] {
  return Array.from(linha(f, id).querySelectorAll<HTMLElement>('td'));
}

function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement | null {
  return el(f).querySelector<HTMLButtonElement>(`button[aria-label="${rotulo}"]`);
}

function botaoTexto(raiz: ParentNode, rotulo: string): HTMLButtonElement[] {
  return Array.from(raiz.querySelectorAll<HTMLButtonElement>('button')).filter((b) => texto(b) === rotulo);
}

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);
}

function foraDaAjuda(raiz: HTMLElement): Element[] {
  return Array.from(raiz.querySelectorAll('*')).filter((e) => !e.closest('app-ajuda, app-como-funciona, app-apoio'));
}

function conferirClasses(raiz: HTMLElement, host = true): void {
  if (host) expect(raiz.getAttribute('class') ?? '', 'host').toBe('');
  for (const e of foraDaAjuda(raiz)) {
    for (const c of Array.from(e.classList)) {
      expect(/^(otz-|pi$|pi-|numeros__|atualizacao__|qr-dialog|novo-numero|janela-modal|dialogo-confirmacao)/.test(c), `${e.tagName}.${c}`).toBe(true);
    }
    for (const a of Array.from(e.attributes)) expect(/^(hlm|brn)/i.test(a.name), `${e.tagName}[${a.name}]`).toBe(false);
  }
  expect(foraDaAjuda(raiz).filter((e) => /^(NG-ICON|HLM-SPINNER)$/.test(e.tagName))).toEqual([]);
}

const PROIBIDAS: RegExp[] = [/atendentes?/i, /assistente/i, /vendedor/i, /\bbot\b/i, /evolution|manager/i, /[A-Z]+_[A-Z_]+/];

function vocabulario(raiz: Element, comTexto = true): string[] {
  const achados: string[] = [];
  const pedacos = comTexto ? [raiz.textContent ?? ''] : [];
  for (const e of [raiz, ...Array.from(raiz.querySelectorAll('*'))]) {
    for (const a of ['title', 'aria-label', 'placeholder', 'alt']) {
      const v = e.getAttribute(a);
      if (v) pedacos.push(v);
    }
  }
  for (const p of pedacos) for (const r of PROIBIDAS) if (r.test(p)) achados.push(`${r}: ${p.slice(0, 160)}`);
  return achados;
}

function semProibidas(frase: string): void {
  for (const r of PROIBIDAS) expect(r.test(frase), frase).toBe(false);
}

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
});

// ===========================================================================================
describe('Números com diálogos falsos', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
  });

  // -----------------------------------------------------------------------------------------
  describe('CA21.1 números: só o design system', () => {
    for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as PerfilInstalacao[]) {
      it(`test_ca21_1_numeros ${perfil}: normal, vazio, erro, carregando e só leitura`, async () => {
        configurar({ perfil });
        let f = TestBed.createComponent(NumerosPage);
        await bombear(f);
        conferirClasses(el(f));
        pedidoLista().flush(TODOS);
        await bombear(f);
        conferirClasses(el(f));
        f.destroy();
        TestBed.inject(NumerosService).lista.set([]);
        f = await abrir([]);
        conferirClasses(el(f));
        f.destroy();
        f = TestBed.createComponent(NumerosPage);
        await bombear(f);
        pedidoLista().flush({ detail: 'x' }, { status: 500, statusText: 'x' });
        await bombear(f);
        conferirClasses(el(f));
        f.destroy();
      });
    }

    it('só leitura: também só o design system', async () => {
      configurar({ eu: soVer() });
      const f = await abrir();
      conferirClasses(el(f));
      f.destroy();
    });
  });

  // -----------------------------------------------------------------------------------------
  describe('CA21.11 números: cabeçalho e tabela', () => {
    it('test_ca21_11_cabecalho: subtítulo "…a esta instalação…", Conectar novo e a ajuda só com editar', async () => {
      configurar();
      let f = await abrir();
      const cab = el(f).querySelector('header.otz-cabecalho-pagina')!;
      expect(texto(cab.querySelector('h1'))).toBe('Números');
      expect(texto(cab.querySelector('.otz-cabecalho-pagina__subtitulo'))).toBe(
        // Spec 38 (D10): "celulares" virou "números" e "status" virou "conexão"
        'Os números conectados a esta instalação. A conexão se atualiza sozinha a cada 15 segundos.',
      );
      const acoes = cab.querySelector('.otz-cabecalho-pagina__acoes')!;
      const conectar = botaoTexto(acoes, 'Conectar novo');
      expect(conectar.length).toBe(1);
      expect(conectar[0].querySelector('i.pi.pi-plus[aria-hidden="true"]')).not.toBeNull();
      expect(acoes.querySelector('app-ajuda[data-ajuda="numeros.conectarNovo"]')).not.toBeNull();
      expect(el(f).querySelector('app-ajuda[data-ajuda="acesso.soLeitura"]')).toBeNull();
      expect(el(f).querySelector('app-como-funciona')).not.toBeNull();
      f.destroy();
      TestBed.resetTestingModule();
      configurar({ eu: soVer() });
      f = await abrir();
      expect(botaoTexto(el(f), 'Conectar novo')).toEqual([]);
      expect(el(f).querySelector('app-ajuda[data-ajuda="numeros.conectarNovo"]')).toBeNull();
      expect(el(f).querySelector('header app-ajuda[data-ajuda="acesso.soLeitura"]')).not.toBeNull();
      f.destroy();
    });

    it('test_ca21_11_tabela: otz-tabela-rolagem, colunas do fragmento, "Ações" só para leitor de tela', async () => {
      configurar();
      const f = await abrir();
      const tabela = el(f).querySelector('table.otz-tabela')!;
      expect(tabela.parentElement!.classList.contains('otz-tabela-rolagem')).toBe(true);
      const h2 = document.getElementById(tabela.getAttribute('aria-labelledby')!)!;
      expect(texto(h2)).toBe('Números'); // Spec 38 (D10): era "Celulares"
      expect(el(f).querySelector(`section[aria-labelledby="${h2.id}"]`)).not.toBeNull();
      const ths = Array.from(tabela.querySelectorAll('thead th'));
      expect(ths.map(texto)).toEqual(['Número', 'Telefone', 'Conexão', 'Desde', 'Conversas', 'Ações']); // Spec 38 (D10)
      expect(ths[5].querySelector('.otz-sr-only')).not.toBeNull();
      expect(ths[4].classList.contains('otz-num')).toBe(true);
      // As ajudas da lista ficam fora dos cabeçalhos da tabela
      expect(tabela.querySelector('thead app-ajuda')).toBeNull();
      const acoes = el(f).querySelector('.otz-secao__acoes')!;
      expect(acoes.querySelector('app-ajuda[data-ajuda="numeros.status"]')).not.toBeNull();
      expect(acoes.querySelector('app-ajuda[data-ajuda="numeros.acoes"]')).not.toBeNull();
      f.destroy();
    });

    it('só leitura: sem a ajuda numeros.acoes (as ações não existem)', async () => {
      configurar({ eu: soVer() });
      const f = await abrir();
      expect(el(f).querySelector('app-ajuda[data-ajuda="numeros.acoes"]')).toBeNull();
      expect(el(f).querySelector('app-ajuda[data-ajuda="numeros.status"]')).not.toBeNull();
      f.destroy();
    });

    it('test_ca21_11_principal_instancia_telefone_desde: tag Principal + ajuda só no principal', async () => {
      configurar();
      const f = await abrir();
      const [ap, tel, , desde] = celulas(f, 1);
      expect(texto(ap.querySelector('strong'))).toBe('Ana Exemplo');
      const principal = Array.from(ap.querySelectorAll('.otz-tag')).find((t) => texto(t) === 'Principal')!;
      expect(principal.classList.contains('otz-tag--neutra')).toBe(true);
      expect(principal.classList.contains('otz-tag--pequena')).toBe(true);
      expect(ap.querySelector('app-ajuda[data-ajuda="numeros.principal"]')).not.toBeNull();
      expect(texto(ap.querySelector('code'))).toBe('atend-exemplo');
      expect(texto(ap)).not.toContain('· principal');
      expect(texto(tel)).toBe('(11) 90000-0001');
      expect(texto(desde)).toBe('16/10/2026 09:30');
      // As outras linhas sem Principal
      for (const id of [2, 3, 4, 5]) {
        expect(texto(celulas(f, id)[0])).not.toContain('Principal');
        expect(linha(f, id).querySelector('app-ajuda[data-ajuda="numeros.principal"]')).toBeNull();
      }
      const [, tel2, , desde2] = celulas(f, 2);
      expect(texto(tel2)).toBe('Não pareado');
      expect(tel2.querySelector('em')).not.toBeNull();
      expect(texto(desde2)).toBe('Sem registro');
      expect(desde2.querySelector('em')).not.toBeNull();
      f.destroy();
    });

    it('test_ca21_11_status_em_tag: quatro valores e um fora do contrato, mantendo data-status', async () => {
      configurar();
      const f = await abrir();
      const esperado: [number, string, string, string | null, string][] = [
        [1, 'conectado', 'Conectado', 'otz-tag--concluido', 'pi-check-circle'],
        [2, 'conectando', 'Conectando', 'otz-tag--andamento', 'pi-spinner'],
        [3, 'desconectado', 'Desconectado', 'otz-tag--erro', 'pi-times-circle'],
        [4, 'desconhecido', 'Sem verificação ainda', null, 'pi-circle'],
        [5, 'qrcode', 'qrcode', null, 'pi-circle'],
      ];
      for (const [id, valor, rotulo, classe, icone] of esperado) {
        const st = celulas(f, id)[2].querySelector('[data-status]')!;
        expect(st.getAttribute('data-status')).toBe(valor);
        const tag = st.querySelector('.otz-tag')!;
        expect(texto(tag)).toBe(rotulo);
        const variantes = Array.from(tag.classList).filter((c) => /^otz-tag--(concluido|andamento|erro|externo|novo|neutra)$/.test(c));
        expect(variantes).toEqual(classe ? [classe] : []);
        const i = tag.querySelector('i')!;
        expect(i.classList.contains('pi')).toBe(true);
        expect(i.classList.contains(icone)).toBe(true);
        expect(i.getAttribute('aria-hidden')).toBe('true');
        // Sem animação forçada no spinner
        expect(i.classList.contains('pi-spin')).toBe(false);
      }
      f.destroy();
    });

    it('status fora do contrato com nome de Object.prototype ("constructor"): texto cru e tag padrão', async () => {
      configurar();
      const f = await abrir([numero(9, { apelido: 'Gil Teste', status: 'constructor' as never })]);
      const tag = celulas(f, 9)[2].querySelector('[data-status] .otz-tag')!;
      expect(texto(tag)).toBe('constructor');
      expect(tag.querySelector('i')!.classList.contains('pi-circle')).toBe(true);
      f.destroy();
    });

    it('test_ca21_11_inativo: tag Inativo (pi-pause) + numeros.ativo só com ativo false', async () => {
      configurar();
      const f = await abrir();
      const st = celulas(f, 2)[2];
      const inativo = Array.from(st.querySelectorAll('.otz-tag')).find((t) => texto(t) === 'Inativo')!;
      expect(inativo.classList.contains('otz-tag--pequena')).toBe(true);
      expect(inativo.querySelector('i.pi.pi-pause[aria-hidden="true"]')).not.toBeNull();
      expect(st.querySelector('app-ajuda[data-ajuda="numeros.ativo"]')).not.toBeNull();
      for (const id of [1, 3, 4, 5]) {
        expect(texto(celulas(f, id)[2])).not.toContain('Inativo');
        expect(linha(f, id).querySelector('app-ajuda[data-ajuda="numeros.ativo"]')).toBeNull();
      }
      f.destroy();
    });

    it('test_ca21_11_milhar: 1240 → 1.240, 0 e 1 como estão, 1234567 → 1.234.567, em otz-num', async () => {
      configurar();
      const f = await abrir([...TODOS, numero(6, { apelido: 'Fê Teste', conversas: 1234567 })]);
      const conv = (id: number) => celulas(f, id)[4];
      expect(texto(conv(1))).toBe('1.240');
      expect(texto(conv(2))).toBe('0');
      expect(texto(conv(3))).toBe('1');
      expect(texto(conv(6))).toBe('1.234.567');
      expect(conv(1).classList.contains('otz-num')).toBe(true);
      f.destroy();
    });

    it('apelido hostil (HTML, RTL, emoji) vira texto na célula e nos aria-label', async () => {
      configurar();
      const hostil = '<img src=x onerror=alert(1)> مرحبا 🌸';
      const f = await abrir([numero(8, { apelido: hostil })]);
      expect(linha(f, 8).querySelector('img, script')).toBeNull();
      expect(texto(celulas(f, 8)[0].querySelector('strong'))).toBe(hostil);
      const rotulos = Array.from(linha(f, 8).querySelectorAll('button')).map((b) => b.getAttribute('aria-label'));
      expect(rotulos).toContain(`Desconectar ${hostil}`); // Spec 38 (D9): número conectado => Desconectar, sem Reconectar
      expect(rotulos).toContain(`Excluir ${hostil}`);
      f.destroy();
    });
  });

  // -----------------------------------------------------------------------------------------
  describe('CA21.12 números: ações da linha', () => {
    it('test_ca21_12_botoes_visiveis: Reconectar, Desconectar, Desativar/Ativar e Excluir com aria-label e title', async () => {
      configurar();
      const f = await abrir();
      for (const n of TODOS) {
        const acoes = celulas(f, n.id)[5];
        const botoes = Array.from(acoes.querySelectorAll<HTMLButtonElement>('button'));
        const alternar = n.ativo ? 'Desativar' : 'Ativar';
        // Spec 38 (D9): rótulos de texto nas ações e as ações conforme o estado (Reconectar só sem conexão;
        // Desconectar só conectado ou conectando)
        const esperado: [string, string, string][] = [];
        if (n.status !== 'conectado') esperado.push(['Reconectar', `Reconectar ${n.apelido}`, 'pi-refresh']);
        if (n.status === 'conectado' || n.status === 'conectando') {
          esperado.push(['Desconectar', `Desconectar ${n.apelido}`, 'pi-sign-out']);
        }
        esperado.push([alternar, `${alternar} ${n.apelido}`, n.ativo ? 'pi-pause' : 'pi-play']);
        expect(botoes.length, n.apelido).toBe(esperado.length + 1);
        esperado.forEach(([texto_, rotulo, icone], i) => {
          expect(botoes[i].getAttribute('aria-label')).toBe(rotulo);
          expect(texto(botoes[i]), rotulo).toBe(texto_);
          expect(botoes[i].classList.contains('otz-botao--icone')).toBe(false);
          expect(botoes[i].querySelector(`i.pi.${icone}[aria-hidden="true"]`)).not.toBeNull();
          expect(botoes[i].disabled).toBe(false);
        });
        expect(botoes[botoes.length - 1].querySelector('i.pi.pi-trash[aria-hidden="true"]')).not.toBeNull();
        expect(texto(botoes[botoes.length - 1])).toBe('Excluir');
        // Visíveis sem hover nem foco
        for (const e of [acoes, ...Array.from(acoes.querySelectorAll('*'))]) {
          const c = e.getAttribute('class') ?? '';
          expect(/opacity-0|invisible|group-hover|\bhidden\b/.test(c), c).toBe(false);
          expect(e.hasAttribute('hidden')).toBe(false);
          expect((e as HTMLElement).style.display).not.toBe('none');
          expect((e as HTMLElement).style.opacity).not.toBe('0');
        }
      }
      f.destroy();
    });

    it('test_ca21_12_excluir_com_motivo: principal e com conversas desabilitado, motivo em aria-label, title e texto', async () => {
      configurar();
      const f = await abrir();
      // Excluir é sempre o último botão (Spec 38, D9: os anteriores variam com a conexão)
      const ex = (id: number) => Array.from(celulas(f, id)[5].querySelectorAll<HTMLButtonElement>('button')).at(-1)!;
      expect(ex(1).disabled).toBe(true);
      expect(ex(1).getAttribute('aria-label')).toBe('Excluir Ana Exemplo: o número principal não sai');
      expect(ex(1).getAttribute('title')).toBe('O número principal não sai');
      expect(texto(celulas(f, 1)[5].querySelector('[data-motivo]'))).toBe('O número principal não sai');
      expect(ex(3).disabled).toBe(true);
      expect(ex(3).getAttribute('aria-label')).toBe('Excluir Carla Teste: tem conversas: desative');
      expect(texto(celulas(f, 3)[5].querySelector('[data-motivo]'))).toBe('Tem conversas: desative');
      // Excluíveis: sem motivo, habilitados, title "Excluir"
      for (const id of [2, 4, 5]) {
        expect(ex(id).disabled).toBe(false);
        expect(texto(ex(id))).toBe('Excluir'); // Spec 38 (D9): rótulo de texto, sem title
        expect(celulas(f, id)[5].querySelector('[data-motivo]')).toBeNull();
      }
      ex(1).click();
      await bombear(f);
      expect(confirmacao.perguntar).not.toHaveBeenCalled();
      f.destroy();
    });

    it('test_ca21_12_linha_ocupada_e_outra_linha: só o "Aguarde" desabilitado; outra linha não dispara nada', async () => {
      configurar();
      const f = await abrir();
      botao(f, 'Desativar Davi Teste')!.click();
      await bombear(f);
      confirmacao.responder(true); // Spec 37 (D4)
      await bombear(f);
      const patch = http.expectOne((r) => r.method === 'PATCH' && r.url === '/api/numeros/4');
      expect(patch.request.body).toEqual({ ativo: false });
      const acoes = celulas(f, 4)[5];
      const botoes = Array.from(acoes.querySelectorAll<HTMLButtonElement>('button'));
      expect(botoes.length).toBe(1);
      expect(texto(botoes[0])).toBe('Aguarde'); // Spec 38 (D9): rótulo de texto
      expect(botoes[0].disabled).toBe(true);
      expect(botoes[0].getAttribute('aria-busy')).toBe('true');
      expect(botoes[0].querySelector('i.pi.pi-spinner[aria-hidden="true"]')).not.toBeNull();
      // Clique em outra linha enquanto esta está ocupada: nenhuma requisição, nenhuma confirmação
      botao(f, 'Reconectar Eva Teste')!.click();
      botao(f, 'Ativar Bruno Teste')!.click();
      botao(f, 'Desconectar Ana Exemplo')!.click();
      botao(f, 'Excluir Eva Teste')!.click();
      await bombear(f);
      http.expectNone((r) => r.method !== 'GET');
      expect(confirmacao.perguntar).toHaveBeenCalledTimes(1); // só a do Desativar (Spec 37, D4)
      patch.flush({ ...DAVI, ativo: false });
      await bombear(f);
      expect(avisos()).toContain('sucesso|Davi Teste desativado.');
      pedidoLista().flush(TODOS);
      await bombear(f);
      expect(botao(f, 'Aguarde: ação em andamento em Davi Teste')).toBeNull();
      f.destroy();
    });

    // Spec 21 (CA21.12) pedia que o botão ocupado dissesse em qual linha a ação está andando. Na spec 38 ele virou
    // só o texto "Aguarde": o nome acessível perdeu a referência à linha (ver relatório do QA).
    it('test_ca21_12_aguarde_aria_label_cita_a_linha (comportamento anterior à spec 38)', async () => {
      configurar();
      const f = await abrir();
      botao(f, 'Desativar Davi Teste')!.click();
      await bombear(f);
      confirmacao.responder(true);
      await bombear(f);
      http.expectOne((r) => r.method === 'PATCH' && r.url === '/api/numeros/4');
      const ocupado = celulas(f, 4)[5].querySelector('button[aria-busy="true"]')!;
      expect(ocupado.getAttribute('aria-label')).toBe('Aguarde: ação em andamento em Davi Teste');
      f.destroy();
    });

    it('Ativar com erro: aviso, linha volta e nenhuma recarga', async () => {
      configurar();
      const f = await abrir();
      botao(f, 'Ativar Bruno Teste')!.click();
      await bombear(f);
      const p = http.expectOne((r) => r.method === 'PATCH' && r.url === '/api/numeros/2');
      expect(p.request.body).toEqual({ ativo: true });
      p.flush({ detail: 'Não pode' }, { status: 409, statusText: 'x' });
      await bombear(f);
      expect(avisos()).toContain('erro|Não pode');
      expect(botao(f, 'Ativar Bruno Teste')).not.toBeNull();
      http.expectNone('/api/numeros');
      f.destroy();
    });

    it('test_ca21_12_reconectar: duplo clique = um POST; QR abre pela janela com origem; conectado só avisa', async () => {
      configurar();
      const f = await abrir();
      const r = botao(f, 'Reconectar Carla Teste')!;
      r.click();
      r.click();
      await bombear(f);
      const posts = http.match((x) => x.method === 'POST' && x.url === '/api/numeros/3/reconectar');
      expect(posts.length).toBe(1);
      posts[0].flush({ status: 'conectando', qr: { base64: 'data:image/png;base64,AAAA', expira_em: 'x' } });
      await bombear(f);
      expect(janelas.abrir).toHaveBeenCalledTimes(1);
      const [ab] = janelas.abertas;
      expect(ab.componente).toBe(QrDialog);
      expect(ab.opcoes['idTitulo']).toBe('qr-titulo');
      expect(ab.opcoes['idDescricao']).toBe('qr-instrucao');
      expect(typeof ab.opcoes['origem']).toBe('function');
      expect((ab.opcoes['origem'] as () => HTMLElement | null)()).toBe(botao(f, 'Reconectar Carla Teste'));
      // Com o QR aberto, outro Reconectar não faz nada
      botao(f, 'Reconectar Eva Teste')!.click();
      await bombear(f);
      http.expectNone((x) => x.method === 'POST');
      ab.fechar.next('conectado');
      ab.fechar.complete();
      await bombear(f);
      pedidoLista().flush(TODOS);
      expect(statusFalso.atualizar).toHaveBeenCalledTimes(1);
      // Já conectado: aviso e recarga, sem janela
      botao(f, 'Reconectar Eva Teste')!.click();
      await bombear(f);
      http.expectOne('/api/numeros/5/reconectar').flush({ status: 'conectado', qr: null });
      await bombear(f);
      expect(avisos()).toContain('sucesso|Eva Teste já está conectado.');
      pedidoLista().flush(TODOS);
      expect(janelas.abrir).toHaveBeenCalledTimes(1);
      f.destroy();
    });

    it('test_ca21_12_so_leitura: nenhum botão de ação na tabela (spec 13)', async () => {
      configurar({ eu: soVer() });
      const f = await abrir();
      expect(Array.from(el(f).querySelectorAll('tbody button')).filter((b) => !b.closest('app-ajuda'))).toEqual([]);
      expect(el(f).querySelector('[data-motivo]')).toBeNull();
      f.destroy();
    });
  });

  // -----------------------------------------------------------------------------------------
  describe('CA21.13 números: confirmações', () => {
    it('test_ca21_13_desconectar: título, rótulo, mensagem em dois parágrafos, sem perigo; "não" não pede nada', async () => {
      configurar();
      const f = await abrir();
      botao(f, 'Desconectar Ana Exemplo')!.click(); // Spec 38 (D9): só o número conectado tem Desconectar
      expect(botao(f, 'Desconectar Carla Teste')).toBeNull();
      await bombear(f);
      const [p] = confirmacao.perguntas;
      expect(p.titulo).toBe('Desconectar número');
      expect(p.confirmar).toBe('Desconectar');
      expect(p.perigo).toBeFalsy();
      const partes = p.mensagem.split('\n').filter((x) => x.trim());
      expect(partes).toEqual([
        'Ana Exemplo sai dos aparelhos conectados do WhatsApp e o sistema para de receber as mensagens dele.',
        'Para voltar, use Reconectar e leia o QR de novo no celular.',
      ]);
      confirmacao.responder(false);
      await bombear(f);
      http.expectNone((r) => r.method !== 'GET');
      f.destroy();
    });

    it('test_ca21_13_desconectar_sim: POST, aviso, recarga e status.atualizar()', async () => {
      configurar();
      const f = await abrir();
      botao(f, 'Desconectar Ana Exemplo')!.click();
      await bombear(f);
      confirmacao.responder(true);
      await bombear(f);
      const post = http.expectOne((r) => r.method === 'POST' && r.url === '/api/numeros/1/desconectar');
      expect(texto(celulas(f, 1)[5].querySelector('button[aria-busy="true"]'))).toBe('Aguarde');
      post.flush(ANA);
      await bombear(f);
      expect(avisos()).toContain('sucesso|Ana Exemplo desconectado.');
      pedidoLista().flush(TODOS);
      expect(statusFalso.atualizar).toHaveBeenCalledTimes(1);
      f.destroy();
    });

    it('test_ca21_13_excluir: perigo true, mensagem neutra em dois parágrafos; sim = DELETE; erro recarrega', async () => {
      configurar();
      const f = await abrir();
      botao(f, 'Excluir Davi Teste')!.click();
      await bombear(f);
      const [p] = confirmacao.perguntas;
      expect(p.titulo).toBe('Excluir número');
      expect(p.confirmar).toBe('Excluir');
      expect(p.perigo).toBe(true);
      expect(p.mensagem.split('\n').filter((x) => x.trim())).toEqual([
        'A conexão atend-exemplo-4 é excluída do serviço de WhatsApp e Davi Teste sai desta instalação.',
        'Não dá para desfazer.',
      ]);
      confirmacao.responder(true);
      await bombear(f);
      http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/numeros/4').flush(
        { ok: false, erro: 'evolution_indisponivel' },
        { status: 502, statusText: 'x' },
      );
      await bombear(f);
      expect(avisos()).toContain('erro|O serviço de conexão com o WhatsApp não respondeu. Tente de novo em instantes.');
      // Recarrega também no erro
      pedidoLista().flush(TODOS);
      expect(statusFalso.atualizar).not.toHaveBeenCalled();
      f.destroy();
    });

    it('excluir sim com sucesso: aviso "excluído." e recarga', async () => {
      configurar();
      const f = await abrir();
      botao(f, 'Excluir Eva Teste')!.click();
      await bombear(f);
      confirmacao.responder(true);
      await bombear(f);
      http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/numeros/5').flush({ ok: true });
      await bombear(f);
      expect(avisos()).toContain('sucesso|Eva Teste excluído.');
      pedidoLista().flush([ANA]);
      f.destroy();
    });

    it('excluir "não": nenhum DELETE', async () => {
      configurar();
      const f = await abrir();
      botao(f, 'Excluir Eva Teste')!.click();
      await bombear(f);
      confirmacao.responder(false);
      await bombear(f);
      http.expectNone((r) => r.method === 'DELETE');
      f.destroy();
    });
  });

  // -----------------------------------------------------------------------------------------
  describe('CA21.17 números: estados', () => {
    function estado(f: ComponentFixture<unknown>): HTMLElement | null {
      return el(f).querySelector<HTMLElement>('section.otz-card .otz-estado');
    }

    it('test_ca21_17_carregando: aria-busy e "Carregando os números" só com a lista vazia', async () => {
      configurar();
      const f = TestBed.createComponent(NumerosPage);
      await bombear(f);
      const e = estado(f)!;
      expect(e.getAttribute('aria-busy')).toBe('true');
      expect(texto(e)).toContain('Carregando os números');
      expect(e.querySelector('img')?.getAttribute('src')).toContain('wait.svg');
      pedidoLista().flush(TODOS);
      await bombear(f);
      TestBed.inject(NumerosService).carregar();
      await bombear(f);
      expect(estado(f)).toBeNull();
      expect(el(f).querySelectorAll('tbody tr').length).toBe(5);
      pedidoLista().flush(TODOS);
      f.destroy();
    });

    it('test_ca21_17_vazio: "Nenhum número cadastrado", texto da decisão 3 e Conectar novo só com editar', async () => {
      configurar();
      let f = await abrir([]);
      let e = estado(f)!;
      expect(texto(e)).toContain('Nenhum número cadastrado');
      expect(texto(e)).toContain('Conecte o primeiro número para começar a receber as mensagens dele aqui.'); // Spec 38 (D10)
      // U5, lote 7 (U20d): estado vazio na marca, com ícone do tema e sem ilustração
      expect(e.querySelector('img')).toBeNull();
      expect(e.querySelector('.otz-estado__icone.pi')).not.toBeNull();
      const b = botaoTexto(e, 'Conectar novo');
      expect(b.length).toBe(1);
      b[0].click();
      await bombear(f);
      expect(janelas.abertas[0].componente).toBe(NovoNumeroDialog);
      expect(janelas.abertas[0].opcoes['idTitulo']).toBe('novo-numero-titulo');
      expect(janelas.abertas[0].opcoes['idDescricao']).toBe('novo-numero-descricao');
      f.destroy();
      TestBed.resetTestingModule();
      configurar({ eu: soVer() });
      f = await abrir([]);
      e = estado(f)!;
      expect(texto(e)).toContain('Nenhum número cadastrado');
      expect(e.querySelectorAll('button').length).toBe(0);
      f.destroy();
    });

    it('test_ca21_17_erro: role=alert, mensagem da API (ou o padrão) e Tentar de novo', async () => {
      configurar();
      const f = TestBed.createComponent(NumerosPage);
      await bombear(f);
      pedidoLista().flush({ detail: 'Sem acesso ao banco' }, { status: 500, statusText: 'x' });
      await bombear(f);
      let e = estado(f)!;
      expect(e.getAttribute('role')).toBe('alert');
      expect(texto(e)).toContain('Não conseguimos carregar os números');
      expect(texto(e)).toContain('Sem acesso ao banco');
      expect(e.querySelector('img')?.getAttribute('src')).toContain('generic-system-error.svg');
      botaoTexto(e, 'Tentar de novo')[0].click();
      await bombear(f);
      pedidoLista().flush('não é json', { status: 502, statusText: 'x' });
      await bombear(f);
      e = estado(f)!;
      expect(texto(e)).toContain('Não foi possível carregar os números. (HTTP 502)');
      botaoTexto(e, 'Tentar de novo')[0].click();
      await bombear(f);
      pedidoLista().flush([ANA]);
      await bombear(f);
      expect(el(f).querySelectorAll('tbody tr').length).toBe(1);
      f.destroy();
    });

    it('test_ca21_17_polling_silencioso: 15 s depois, erro no meio não troca a lista; a próxima atualiza', async () => {
      configurar();
      const f = await abrir();
      vi.advanceTimersByTime(INTERVALO_LISTA_MS);
      await bombear(f);
      expect(estado(f)).toBeNull();
      pedidoLista().flush({ detail: 'caiu' }, { status: 500, statusText: 'x' });
      await bombear(f);
      expect(el(f).querySelectorAll('tbody tr').length).toBe(5);
      expect(el(f).querySelector('[role="alert"]')).toBeNull();
      vi.advanceTimersByTime(INTERVALO_LISTA_MS);
      await bombear(f);
      pedidoLista().flush([ANA, { ...CARLA, status: 'conectado' }]);
      await bombear(f);
      expect(el(f).querySelectorAll('tbody tr').length).toBe(2);
      expect(texto(celulas(f, 3)[2].querySelector('.otz-tag'))).toBe('Conectado');
      f.destroy();
      vi.advanceTimersByTime(INTERVALO_LISTA_MS * 3);
      http.expectNone('/api/numeros');
    });

    it('test_ca21_17_sem_segredos_no_html: campos extras do backend (token, webhook) não aparecem', async () => {
      configurar();
      const segredo = { ...ANA, webhook_token: 'tok-segredo-123', webhook_url: 'https://x.invalid/webhook/abc', hash: 'h4sh' };
      const f = await abrir([segredo]);
      const html = el(f).innerHTML;
      expect(html).not.toContain('tok-segredo-123');
      expect(html).not.toContain('x.invalid');
      expect(html).not.toContain('h4sh');
      f.destroy();
    });
  });

  // -----------------------------------------------------------------------------------------
  describe('CA21.18 a CA21.20 números: vocabulário, ícones e só-ícone (dois perfis)', () => {
    for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as PerfilInstalacao[]) {
      it(`test_ca21_18_numeros_vocabulario ${perfil}: tela, confirmações e avisos neutros`, async () => {
        configurar({ perfil });
        const f = await abrir();
        expect(vocabulario(el(f))).toEqual([]);
        if (perfil === 'ATENDIMENTO') {
          // Spec 38 (D6): no ATENDIMENTO as ações saem da lista (vão para a aba Conexão, coberta em spec38-conexao)
          expect(Array.from(el(f).querySelectorAll('tbody button')).filter((b) => !b.closest('app-ajuda'))).toEqual([]);
          f.destroy();
          return;
        }
        botao(f, 'Desconectar Ana Exemplo')!.click();
        await bombear(f);
        botao(f, 'Excluir Davi Teste')!.click();
        await bombear(f);
        for (const p of confirmacao.perguntas) {
          semProibidas(p.titulo);
          semProibidas(p.mensagem);
          semProibidas(p.confirmar);
        }
        // Avisos de sucesso e de erro (502 traduzido)
        confirmacao.responder(true);
        await bombear(f);
        http.expectOne((r) => r.method === 'DELETE').flush({ ok: false, erro: 'evolution_licenca' }, { status: 502, statusText: 'x' });
        await bombear(f);
        pedidoLista().flush(TODOS);
        for (const a of avisos()) semProibidas(a);
        // A tela vazia também
        TestBed.inject(NumerosService).lista.set([]);
        await bombear(f);
        expect(vocabulario(el(f))).toEqual([]);
        f.destroy();
      });
    }

    it('textos de ajuda de Números (abertos) sem o vocabulário proibido', () => {
      for (const chave of [
        'numeros.pareamento',
        'numeros.conectarNovo',
        'numeros.principal',
        'numeros.status',
        'numeros.ativo',
        'numeros.acoes',
        'numeros.apelido',
        'acesso.soLeitura',
      ] as const) {
        const e = TEXTOS[chave] as unknown as { texto?: unknown; frases?: unknown[]; titulo?: string; rotulo?: string };
        const partes = [e.titulo ?? '', e.rotulo ?? ''];
        if (e.texto) partes.push(textoDe(e.texto as never));
        for (const fr of e.frases ?? []) partes.push(textoDe(fr as never));
        for (const p of partes) semProibidas(p);
      }
    });

    it('test_ca21_19_numeros: toda tag tem texto; todo ícone é i.pi[aria-hidden]', async () => {
      configurar();
      const f = await abrir();
      for (const i of Array.from(el(f).querySelectorAll('i')).filter((x) => !x.closest('app-ajuda, app-como-funciona'))) {
        expect(i.classList.contains('pi'), i.outerHTML).toBe(true);
        expect(i.getAttribute('aria-hidden'), i.outerHTML).toBe('true');
      }
      for (const t of Array.from(el(f).querySelectorAll('.otz-tag'))) expect(texto(t)).not.toBe('');
      f.destroy();
    });

    it('test_ca21_20_numeros: todo botão sem texto visível tem aria-label e title (também na linha ocupada)', async () => {
      configurar();
      const f = await abrir();
      const conferir = () => {
        for (const b of foraDaAjuda(el(f)).filter((e) => e.tagName === 'BUTTON' || e.tagName === 'A')) {
          const clone = b.cloneNode(true) as HTMLElement;
          clone.querySelectorAll('.otz-sr-only').forEach((s) => s.remove());
          if (!texto(clone)) {
            expect((b.getAttribute('aria-label') ?? '').trim(), b.outerHTML).not.toBe('');
            expect((b.getAttribute('title') ?? '').trim(), b.outerHTML).not.toBe('');
          }
        }
      };
      conferir();
      botao(f, 'Desativar Davi Teste')!.click();
      await bombear(f);
      confirmacao.responder(true); // Spec 37 (D4)
      await bombear(f);
      conferir();
      http.expectOne((r) => r.method === 'PATCH').flush({ ...DAVI, ativo: false });
      await bombear(f);
      pedidoLista().flush(TODOS);
      f.destroy();
    });
  });
});

// ===========================================================================================
// Volta 1: com a JanelaModal e a Confirmacao de verdade.
describe('Volta 1: Números com as janelas reais', () => {
  type Metodo = PropertyDescriptor | undefined;
  let originalShowModal: Metodo;
  let originalClose: Metodo;

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    originalShowModal = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal');
    originalClose = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close');
    Object.defineProperty(HTMLDialogElement.prototype, 'showModal', {
      configurable: true,
      writable: true,
      value: function (this: HTMLDialogElement) {
        this.setAttribute('open', '');
      },
    });
    Object.defineProperty(HTMLDialogElement.prototype, 'close', {
      configurable: true,
      writable: true,
      value: function (this: HTMLDialogElement) {
        this.removeAttribute('open');
      },
    });
  });

  afterEach(() => {
    document.querySelectorAll('app-janela-modal, app-dialogo-confirmacao').forEach((h) => h.remove());
    if (originalShowModal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', originalShowModal);
    else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['showModal'];
    if (originalClose) Object.defineProperty(HTMLDialogElement.prototype, 'close', originalClose);
    else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['close'];
  });

  function hosts(seletor = 'app-janela-modal, app-dialogo-confirmacao'): Element[] {
    return Array.from(document.body.querySelectorAll(seletor));
  }

  async function abrirQrPeloReconectar(f: ComponentFixture<NumerosPage>, apelido = 'Carla Teste', id = 3): Promise<void> {
    botao(f, `Reconectar ${apelido}`)!.click();
    await bombear(f);
    http
      .expectOne(`/api/numeros/${id}/reconectar`)
      .flush({ status: 'conectando', qr: { base64: 'data:image/png;base64,AAAA', expira_em: 'x' } });
    await bombear(f);
  }

  it('test_volta1_destruir_com_qr_aberto: fecha a janela, tira o host e nenhum /qr depois', async () => {
    configurar({ reais: true });
    const f = await abrir();
    await abrirQrPeloReconectar(f);
    expect(hosts('app-janela-modal').length).toBe(1);
    expect(document.querySelector('app-janela-modal img[data-qr]')).not.toBeNull();
    // Uma consulta do QR acontece com a tela aberta
    vi.advanceTimersByTime(INTERVALO_QR_MS);
    await bombear(f);
    const emVoo = http.expectOne('/api/numeros/3/qr');
    f.destroy();
    expect(hosts()).toEqual([]);
    expect(emVoo.cancelled).toBe(true);
    vi.advanceTimersByTime(INTERVALO_QR_MS * 10);
    http.expectNone((r) => r.url.endsWith('/qr'));
    http.expectNone('/api/numeros');
  });

  it('test_volta1_destruir_com_desconectar_aberto: tira o diálogo e nenhum POST acontece', async () => {
    configurar({ reais: true });
    const f = await abrir();
    botao(f, 'Desconectar Ana Exemplo')!.click();
    await bombear(f);
    const host = hosts('app-dialogo-confirmacao');
    expect(host.length).toBe(1);
    const sim = host[0].querySelector<HTMLButtonElement>('button[data-resposta="sim"]')!;
    f.destroy();
    expect(hosts()).toEqual([]);
    // Mesmo um clique no botão que sobrou em memória não faz nada
    sim.click();
    http.expectNone((r) => r.method === 'POST');
  });

  it('test_volta1_destruir_com_excluir_aberto: tira o diálogo e nenhum DELETE acontece', async () => {
    configurar({ reais: true });
    const f = await abrir();
    botao(f, 'Excluir Davi Teste')!.click();
    await bombear(f);
    expect(hosts('app-dialogo-confirmacao').length).toBe(1);
    const sim = hosts('app-dialogo-confirmacao')[0].querySelector<HTMLButtonElement>('button[data-resposta="sim"]')!;
    f.destroy();
    expect(hosts()).toEqual([]);
    sim.click();
    http.expectNone((r) => r.method === 'DELETE');
  });

  it('destruir com o Conectar novo aberto: tira a janela e nada é enviado', async () => {
    configurar({ reais: true });
    const f = await abrir();
    botaoTexto(el(f), 'Conectar novo')[0].click();
    await bombear(f);
    expect(hosts('app-janela-modal').length).toBe(1);
    f.destroy();
    expect(hosts()).toEqual([]);
    http.expectNone((r) => r.method === 'POST');
  });

  it('test_volta1_origem_volta_ao_reconectar: Esc no QR devolve o foco ao Reconectar da linha', async () => {
    configurar({ reais: true });
    const f = await abrir();
    botao(f, 'Reconectar Carla Teste')!.focus();
    await abrirQrPeloReconectar(f);
    const dialogo = document.querySelector<HTMLDialogElement>('app-janela-modal dialog')!;
    expect(dialogo.getAttribute('role')).toBe('dialog');
    expect(texto(document.getElementById(dialogo.getAttribute('aria-labelledby')!))).toBe('Conectar Carla Teste');
    expect(dialogo.contains(document.activeElement)).toBe(true);
    dialogo.dispatchEvent(new Event('cancel', { cancelable: true }));
    await bombear(f);
    expect(hosts()).toEqual([]);
    expect(document.activeElement).toBe(botao(f, 'Reconectar Carla Teste'));
    // Fechar recarrega a lista e, desde a spec 37, sempre pede o status (Esc devolve undefined mesmo conectado)
    pedidoLista().flush(TODOS);
    expect(statusFalso.atualizar).toHaveBeenCalledTimes(1);
    f.destroy();
  });

  it('confirmação real: Desconectar em dois parágrafos sem perigo; Excluir com otz-botao--perigo', async () => {
    configurar({ reais: true });
    const f = await abrir();
    botao(f, 'Desconectar Ana Exemplo')!.click();
    await bombear(f);
    let d = document.querySelector<HTMLDialogElement>('app-dialogo-confirmacao dialog')!;
    expect(d.getAttribute('role')).toBe('alertdialog');
    expect(Array.from(document.getElementById(d.getAttribute('aria-describedby')!)!.querySelectorAll('p')).length).toBe(2);
    expect(d.querySelector('button[data-resposta="sim"]')!.classList.contains('otz-botao--perigo')).toBe(false);
    expect(vocabulario(d)).toEqual([]);
    d.querySelector<HTMLButtonElement>('button[data-resposta="nao"]')!.click();
    await bombear(f);
    expect(hosts()).toEqual([]);
    http.expectNone((r) => r.method === 'POST');
    botao(f, 'Excluir Davi Teste')!.click();
    await bombear(f);
    d = document.querySelector<HTMLDialogElement>('app-dialogo-confirmacao dialog')!;
    expect(d.querySelector('button[data-resposta="sim"]')!.classList.contains('otz-botao--perigo')).toBe(true);
    expect(texto(d.querySelector('h2'))).toBe('Excluir número');
    expect(vocabulario(d)).toEqual([]);
    conferirClasses(hosts('app-dialogo-confirmacao')[0] as HTMLElement, false);
    d.dispatchEvent(new Event('cancel', { cancelable: true }));
    await bombear(f);
    http.expectNone((r) => r.method === 'DELETE');
    f.destroy();
  });
});
