import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { FaixaDaCobrancaService } from './faixa-de-cobranca.service';
import { PainelDoClienteService } from './painel-do-cliente.service';
import { TEXTO_DO_LIMITE, TEXTO_DO_USO_ALTO, UsoService, mesPorExtenso } from './uso.service';

// Plano e pagamento (spec P, P3, D9 e D11; spec A, D19): o uso da IA no mês em cima (sem dólar, sem o valor do limite) e a "Minha assinatura" do responsável (plano, valor, próximo vencimento, aviso de reajuste e as faturas).
// Cliente sem assinatura (a equipe ainda não ligou a cobrança): "em breve". Nada de cancelar nem trocar cartão: "fale com a gente" (D11).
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
        }
        @if (cobranca.dados(); as c) {
          <dl class="cliente-assinatura" data-dados-da-assinatura>
            @if (c.plano) {
              <dt>Plano</dt>
              <dd data-plano>{{ c.plano }}</dd>
            }
            @if (c.valor_centavos) {
              <dt>Valor</dt>
              <dd data-valor>{{ reais(c.valor_centavos) }}</dd>
            }
            @if (c.proximo_vencimento) {
              <dt>Próximo vencimento</dt>
              <dd data-vencimento>{{ dia(c.proximo_vencimento) }}</dd>
            }
          </dl>
          @if (c.reajuste_em && c.reajuste_valor_centavos) {
            <p data-reajuste>
              Novo valor de {{ reais(c.reajuste_valor_centavos) }} a partir do vencimento de
              {{ dia(c.reajuste_em) }}.
            </p>
          }
          @if (c.condicao_ate) {
            <p data-condicao>Condição especial até {{ dia(c.condicao_ate) }}.</p>
          }
          @if (c.historico?.length) {
            <ul class="cliente-faturas" data-historico>
              @for (h of c.historico; track $index) {
                <li>
                  {{ dia(h.vencimento) }} · {{ reais(h.valor_centavos) }} · {{ h.estado }}
                  @if (h.link_fatura && h.estado !== 'pago') {
                    · <a [href]="h.link_fatura" target="_blank" rel="noopener noreferrer">Ver fatura</a>
                  }
                </li>
              }
            </ul>
          }
        } @else if (!cobranca.faixa()) {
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

  protected reais(centavos: number): string {
    return (centavos / 100).toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' });
  }

  protected dia(iso: string): string {
    const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(iso);
    return m ? `${m[3]}/${m[2]}/${m[1]}` : iso;
  }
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
