import { DestroyRef, Injector, afterNextRender, inject } from '@angular/core';
import { NavigationCancel, NavigationEnd, NavigationError, NavigationStart, Router } from '@angular/router';

// Spec U5, U2: quem rola o painel é o <main> do casco (overflow: auto), não a janela; o Router não mexe nele. Este utilitário é o único lugar que cuida disso,
// para o casco do cliente e para o da equipe:
// - navegação para outro caminho abre no topo (mudança só de query ou de fragmento não mexe na rolagem);
// - voltar/avançar do navegador (popstate) restaura a posição que o <main> tinha ao sair daquela entrada, guardada pelo navigationId.
// `ignorar` deixa de fora a navegação que a própria tela já trata (a lista de conversas guarda e restaura a rolagem dela).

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

  const aplicar = (topo: number): void => {
    const main = principal();
    if (!main) return;
    main.scrollTop = topo;
    // A tela nova ainda não desenhou: repete depois do desenho, para a altura já existir
    afterNextRender(() => (main.scrollTop = topo), { injector });
  };

  const assinatura = router.events.subscribe((e) => {
    if (e instanceof NavigationStart) {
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
  inject(DestroyRef).onDestroy(() => assinatura.unsubscribe());
}
