import { DestroyRef, Injector, afterNextRender, inject } from '@angular/core';
import { NavigationCancel, NavigationEnd, NavigationError, NavigationSkipped, NavigationStart, Router } from '@angular/router';

// Spec U5, U2: quem rola o painel é o <main> do casco (overflow: auto), não a janela; o Router não mexe nele. Este utilitário é o único lugar que cuida disso,
// para o casco do cliente e para o da equipe:
// - navegação para outro caminho abre no topo (mudança só de query ou de fragmento não mexe na rolagem);
// - voltar/avançar do navegador (popstate) restaura a posição que o <main> tinha ao sair daquela entrada, guardada pelo navigationId.
// `ignorar` deixa de fora a navegação que a própria tela já trata (a lista de conversas guarda e restaura a rolagem dela).

// Quanto tempo a restauração insiste (ms depois da navegação) enquanto a tela carrega
const ESPERAS_DA_RESTAURACAO_MS = [100, 250, 500, 1000, 2000];

// Quantas entradas de histórico guardam a posição (as mais antigas saem primeiro)
const POSICOES_GUARDADAS = 50;

// Telas de lista e detalhe (ou de abas) que ficam na mesma página: a lista, o detalhe e as abas são rotas filhas e a tela guarda ou mantém a própria rolagem. Navegar
// entre dois caminhos da mesma base não zera o <main>. Em `base`, um segmento que começa com ":" é qualquer valor, e dois caminhos só são da mesma base se esses
// valores forem iguais (a ficha de um cliente não é a de outro). `primeiroFilho` limita o que conta como filho direto (as irmãs da lista não são detalhe dela).
export interface BaseDeListaEDetalhe {
  base: string;
  primeiroFilho?: RegExp;
}

export const BASES_DE_LISTA_E_DETALHE: readonly BaseDeListaEDetalhe[] = [
  // Atendimento: a conversa abre ao lado da lista; /atendimento/indicadores, /sombra, /envios... são outras telas
  { base: '/atendimento', primeiroFilho: /^\d+$/ },
  // Conversas da equipe e a Memória (/conversas/:id/memoria/<aba>), Agentes (/agentes/novo, /agentes/:id) e Serviços
  { base: '/conversas' },
  { base: '/agentes' },
  { base: '/servicos' },
  // As abas da página do número (ABAS_DO_NUMERO), na equipe e no "ver como" do cliente
  { base: '/numeros/:numeroId' },
  { base: '/cliente/whatsapp/numero/:numeroId' },
  // A lista de conversas da ficha do cliente e a conversa aberta ao lado dela
  { base: '/equipe/clientes/:id/conversas' },
];

// A base a que o caminho pertence, com os valores dos segmentos ":" (null se não é de nenhuma)
function baseDoCaminho(caminho: string): string | null {
  const segmentos = caminho.split('/').filter(Boolean);
  for (const { base, primeiroFilho } of BASES_DE_LISTA_E_DETALHE) {
    const modelo = base.split('/').filter(Boolean);
    if (segmentos.length < modelo.length) continue;
    const valores: string[] = [];
    const confere = modelo.every((m, i) => {
      if (m.startsWith(':')) {
        valores.push(segmentos[i]);
        return true;
      }
      return m === segmentos[i];
    });
    if (!confere) continue;
    const filho = segmentos[modelo.length];
    if (filho !== undefined && primeiroFilho && !primeiroFilho.test(filho)) continue;
    return `${base}|${valores.join('/')}`;
  }
  return null;
}

// Os dois caminhos são da mesma lista com detalhe (ou da mesma página com abas)
export function naMesmaBaseDeListaEDetalhe(de: string, para: string): boolean {
  const a = baseDoCaminho(de);
  return a !== null && a === baseDoCaminho(para);
}

export type OpcoesDaRolagem = { ignorar?: (de: string, para: string) => boolean };

export function caminhoDaUrl(url: string): string {
  return url.split(/[?#]/)[0];
}

// Chamar no construtor (contexto de injeção) do casco.
export function rolarAoNavegar(principal: () => HTMLElement | null, opcoes: OpcoesDaRolagem = {}): void {
  const router = inject(Router);
  const injector = inject(Injector);
  // Posição do <main> ao sair de cada entrada de histórico, com o caminho dela: depois de um F5 os navigationId recomeçam em 1 e o do histórico antigo pode
  // coincidir com o de outra página; só se restaura se o caminho guardado for o do destino.
  const posicoes = new Map<number, { caminho: string; topo: number }>();
  let idAtual = router.lastSuccessfulNavigation()?.id ?? 0;
  let caminhoAtual = caminhoDaUrl(router.url);
  let restaurar: { navegacao: number; entrada: number } | undefined;

  const temporizadores = new Set<ReturnType<typeof setTimeout>>();
  const cancelarInsistencia = (): void => {
    temporizadores.forEach(clearTimeout);
    temporizadores.clear();
  };

  // Voltar do navegador para uma tela que ainda carrega os dados: a altura só existe depois e o navegador limita a rolagem. Tenta de novo por um instante
  // e desiste se a pessoa já rolou (a posição deixou de ser a que o utilitário pôs) ou se a posição já foi alcançada.
  const insistir = (main: HTMLElement, topo: number, posta: { valor: number }): void => {
    for (const espera of ESPERAS_DA_RESTAURACAO_MS) {
      const t = setTimeout(() => {
        temporizadores.delete(t);
        if (main.scrollTop !== posta.valor || main.scrollTop >= topo) return;
        main.scrollTop = topo;
        posta.valor = main.scrollTop;
      }, espera);
      temporizadores.add(t);
    }
  };

  const aplicar = (topo: number): void => {
    const main = principal();
    if (!main) return;
    cancelarInsistencia();
    main.scrollTop = topo;
    const posta = { valor: main.scrollTop };
    // A tela nova ainda não desenhou: repete depois do desenho, para a altura já existir
    afterNextRender(
      () => {
        main.scrollTop = topo;
        posta.valor = main.scrollTop;
      },
      { injector },
    );
    if (topo > 0) insistir(main, topo, posta);
  };

  const assinatura = router.events.subscribe((e) => {
    if (e instanceof NavigationStart) {
      cancelarInsistencia();
      posicoes.delete(idAtual);
      posicoes.set(idAtual, { caminho: caminhoAtual, topo: principal()?.scrollTop ?? 0 });
      if (posicoes.size > POSICOES_GUARDADAS) posicoes.delete(posicoes.keys().next().value as number);
      const entrada = e.restoredState?.navigationId;
      restaurar = e.navigationTrigger === 'popstate' && entrada !== undefined ? { navegacao: e.id, entrada } : undefined;
    } else if (e instanceof NavigationEnd) {
      const de = caminhoAtual;
      const para = caminhoDaUrl(e.urlAfterRedirects);
      const guardada = restaurar?.navegacao === e.id ? posicoes.get(restaurar.entrada) : undefined;
      const alvo = guardada?.caminho === para ? guardada.topo : 0;
      idAtual = e.id;
      caminhoAtual = para;
      restaurar = undefined;
      if (de === para || opcoes.ignorar?.(de, para)) return;
      aplicar(alvo);
    } else if (e instanceof NavigationCancel || e instanceof NavigationError || e instanceof NavigationSkipped) {
      restaurar = undefined;
    }
  });
  inject(DestroyRef).onDestroy(() => {
    assinatura.unsubscribe();
    cancelarInsistencia();
  });
}
