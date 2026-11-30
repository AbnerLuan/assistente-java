import { ChangeDetectionStrategy, Component, DestroyRef, inject } from '@angular/core';
import { ActivatedRoute, NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { filter } from 'rxjs';
import { AcessoNaFicha } from './qualidade-da-ia/acesso-na-ficha';

// Spec U5 lote 3, U7: o pai de todas as rotas da ficha de UM cliente (a ficha e as abas Qualidade da IA, Conversas, Indicadores, Envio em massa, Técnico e WhatsApp e IA). Prover o acesso
// aqui, e não em cada aba, faz da visita à ficha uma unidade: a primeira aba que precisa abre o acesso de leitura, as outras o reaproveitam, "Passar a editar" vale para a visita inteira, e ao
// sair da ficha (este componente é destruído) o acesso se encerra. O provedor é do COMPONENTE, não da rota: o injetor de uma rota não é destruído ao sair dela, o do componente é.
@Component({
  selector: 'app-ficha-do-cliente-raiz',
  imports: [RouterOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  providers: [AcessoNaFicha],
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
  `,
  template: `<router-outlet />`,
})
export class FichaDoClienteRaiz {
  constructor() {
    // O componente sobrevive à troca de /equipe/clientes/:id de um cliente para outro: o acesso do cliente anterior se encerra quando o :id da rota muda (a filha direta tem o :id do cliente)
    const rota = inject(ActivatedRoute);
    const acesso = inject(AcessoNaFicha);
    const roteador = inject(Router);
    const sincronizar = (): void => {
      const id = Number(rota.firstChild?.snapshot.paramMap.get('id'));
      // A ficha em si e a aba WhatsApp e IA não usam o acesso: só as demais abas reabrem o de leitura
      const caminho = rota.firstChild?.snapshot.routeConfig?.path ?? '';
      const usa = caminho !== '' && caminho !== 'equipe/clientes/:id' && !caminho.endsWith('/whatsapp-e-ia');
      if (Number.isSafeInteger(id) && id > 0) acesso.clienteDaRota(id, usa);
    };
    const inscricao = roteador.events.pipe(filter((e) => e instanceof NavigationEnd)).subscribe(sincronizar);
    inject(DestroyRef).onDestroy(() => inscricao.unsubscribe());
  }
}
