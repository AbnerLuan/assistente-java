import { DestroyRef, Injector, afterNextRender, inject } from '@angular/core';
import { NavigationCancel, NavigationEnd, NavigationError, NavigationStart, Router } from '@angular/router';

// Spec U5, U2: quem rola o painel é o <main> do casco (overflow: auto), não a janela; o Router não mexe nele. Este utilitário é o único lugar que cuida disso,
// para o casco do cliente e para o da equipe:
// - navegação para outro caminho abre no topo (mudança só de query ou de fragmento não mexe na rolagem);
// - voltar/avançar do navegador (popstate) restaura a posição que o <main> tinha ao sair daquela entrada, guardada pelo navigationId.
// `ignorar` deixa de fora a navegação que a própria tela já trata (a lista de conversas guarda e restaura a rolagem dela).

// Quanto tempo a restauração insiste (ms depois da navegação) enquanto a tela carrega
const ESPERAS_DA_RESTAURACAO_MS = [100, 250, 500, 1000, 2000];

export type OpcoesDaRolagem = { ignorar?: (de: string, para: string) => boolean };

export function caminhoDaUrl(url: string): string {
  return url.split(/[?#]/)[0];
}

// Chamar no construtor (contexto de injeção) do casco.
export function rolarAoNavegar(principal: () => HTMLElement | null, opcoes: OpcoesDaRolagem = {}): void {
  const router = inject(Router);
  const injector = inject(Injector);
  const posicoes = new Map<number, number>();
  let idAtual = router.lastSuccessfulNavigation()?.id ?? 0;
  let caminhoAtual = caminhoDaUrl(router.url);
  let restaurar: number | undefined;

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
      posicoes.set(idAtual, principal()?.scrollTop ?? 0);
      restaurar = e.navigationTrigger === 'popstate' ? e.restoredState?.navigationId : undefined;
    } else if (e instanceof NavigationEnd) {
      const de = caminhoAtual;
      const para = caminhoDaUrl(e.urlAfterRedirects);
      const alvo = restaurar !== undefined ? (posicoes.get(restaurar) ?? 0) : 0;
      idAtual = e.id;
      caminhoAtual = para;
      restaurar = undefined;
      if (de === para || opcoes.ignorar?.(de, para)) return;
      aplicar(alvo);
    } else if (e instanceof NavigationCancel || e instanceof NavigationError) {
      restaurar = undefined;
    }
  });
  inject(DestroyRef).onDestroy(() => {
    assinatura.unsubscribe();
    cancelarInsistencia();
  });
}
