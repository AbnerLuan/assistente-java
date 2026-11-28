import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { FaixaDaCobrancaService } from './faixa-de-cobranca.service';
import { PainelDoClienteService } from './painel-do-cliente.service';
import { TEXTO_DO_LIMITE, TEXTO_DO_USO_ALTO, UsoService, mesPorExtenso } from './uso.service';

// Plano e pagamento (spec P, P3, D9 e D11): o uso da IA no mês em cima (sem dólar, sem o valor do limite) e a assinatura. A "Minha assinatura" da A1 (plano, valor, vencimento e histórico) ainda não existe:
// o responsável vê um aviso de que vem em breve, e a faixa da cobrança (A1) aparece quando a API a trouxer. Nada de cancelar nem trocar cartão: "fale com a gente" (D11).
@Component({
  selector: 'app-plano-do-cliente',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Plano e pagamento</h1>

    <section class="otz-card" aria-labelledby="plano-uso" data-uso>
      <h2 class="otz-secao__titulo" id="plano-uso">Uso da IA neste mês</h2>
      @if (usoService.uso(); as u) {
        <p class="cliente-destaque__numero" data-respostas>{{ u.respostas_da_ia }}</p>
        <p class="otz-kpi__referencia" data-mes>
          respostas da IA em {{ mes() }}
          @if (u.franquia !== null) {
            <span data-franquia> de {{ u.franquia }} incluídas no seu plano</span>
          }
        </p>
        @if (u.franquia !== null) {
          <progress
            class="cliente-progresso"
            [value]="barra()"
            [max]="u.franquia"
            [attr.aria-label]="'Respostas da IA usadas no mês'"
            data-barra
          ></progress>
        }
        @if (u.situacao === 'alto') {
          <div class="otz-mensagem otz-mensagem--alerta" role="status" data-situacao="alto">
            <i class="pi pi-info-circle" aria-hidden="true"></i><span>{{ textoAlto }}</span>
          </div>
        } @else if (u.situacao === 'no_limite') {
          <div class="otz-mensagem otz-mensagem--erro" role="alert" data-situacao="no_limite">
            <i class="pi pi-exclamation-triangle" aria-hidden="true"></i
            ><span>{{ textoLimite }}</span>
          </div>
        }
      } @else if (usoService.falhou()) {
        <p class="otz-kpi__referencia" data-uso-indisponivel>
          Não foi possível ler o uso agora. Tente de novo em instantes.
        </p>
      } @else {
        <p class="otz-kpi__referencia" data-uso-carregando>Carregando…</p>
      }
    </section>

    @if (painel.painel()?.responsavel) {
      <section class="otz-card" aria-labelledby="plano-assinatura" data-assinatura>
        <h2 class="otz-secao__titulo" id="plano-assinatura">Minha assinatura</h2>
        @if (cobranca.faixa(); as f) {
          <p data-situacao-da-assinatura>{{ f.texto }}</p>
          @if (f.pagar) {
            <a
              class="otz-botao cliente-alvo"
              [href]="f.pagar"
              target="_blank"
              rel="noopener noreferrer"
              data-pagar
              >Pagar</a
            >
          }
        } @else {
          <p data-em-breve>
            Assinatura: em breve. Aqui você vai ver o seu plano, o valor, o próximo vencimento e as
            faturas.
          </p>
        }
      </section>
    }

    <section class="otz-card" aria-labelledby="plano-ajuda" data-fale-com-a-gente>
      <h2 class="otz-secao__titulo" id="plano-ajuda">Cancelar ou mudar a forma de pagamento</h2>
      <p>Para cancelar ou mudar a forma de pagamento, fale com a gente.</p>
      @if (painel.painel()?.suporte; as s) {
        <a class="otz-botao cliente-alvo" [href]="s.link" target="_blank" rel="noopener noreferrer"
          ><i class="pi pi-whatsapp" aria-hidden="true"></i>Fale com a gente</a
        >
      }
    </section>
  `,
})
export class PlanoPage {
  protected readonly usoService = inject(UsoService);
  protected readonly cobranca = inject(FaixaDaCobrancaService);
  protected readonly painel = inject(PainelDoClienteService);

  protected readonly textoAlto = TEXTO_DO_USO_ALTO;
  protected readonly textoLimite = TEXTO_DO_LIMITE;
  protected readonly mes = computed(() => mesPorExtenso(this.usoService.uso()?.mes ?? ''));
  // A barra nunca passa da franquia (o uso pode passar dela: a franquia só informa)
  protected readonly barra = computed(() => {
    const u = this.usoService.uso();
    return u?.franquia ? Math.min(u.respostas_da_ia, u.franquia) : 0;
  });

  constructor() {
    this.usoService.carregar();
    this.cobranca.carregar();
  }
}
