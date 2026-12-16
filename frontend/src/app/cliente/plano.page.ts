import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { DadosCadastraisService } from './dados-cadastrais.service';
import { documentoEscondido } from './dados-cadastrais';
import { Cobranca, FaixaDaCobrancaService } from './faixa-de-cobranca.service';
import { PainelDoClienteService } from './painel-do-cliente.service';
import { TEXTO_DO_LIMITE, TEXTO_DO_USO_ALTO, UsoService, mesPorExtenso } from './uso.service';

// Plano e pagamento (spec P, P3, D9 e D11; spec A, D19): o uso da IA no mês em cima (sem dólar, sem o valor do limite) e a "Minha assinatura" do responsável (plano, valor, próximo vencimento, aviso de reajuste e as faturas).
// Cliente sem assinatura (a equipe ainda não ligou a cobrança): o cartão não aparece (W1, D7). Nada de cancelar nem trocar cartão: "fale com a gente" (D11).
@Component({
  selector: 'app-plano-do-cliente',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Plano e pagamento</h1>

    @if (teste(); as t) {
      <section class="otz-card" aria-labelledby="plano-teste" data-teste>
        <h2 class="otz-secao__titulo" id="plano-teste" data-teste-titulo>Seu teste</h2>
        <p data-teste-ate>
          @if (t.dia !== null) {
            Dia {{ t.dia }} de {{ t.total }} · termina em {{ t.termina }}
          } @else {
            Termina em {{ t.termina }}
          }
        </p>
        @if (t.plano) {
          <p data-teste-plano>
            Plano {{ t.plano }}@if (t.parcelado) {
              · {{ t.parcelado }}
            } @else if (t.valor) {
              · {{ t.valor }} por mês
            }
          </p>
        }
        @if (t.podeCadastrarCartao) {
          <p data-cartao-no-teste>
            Cadastre o cartão agora: a cobrança só começa depois do teste, e nada é cobrado antes do 31º dia.
          </p>
          <button
            type="button"
            class="otz-botao cliente-alvo"
            [disabled]="cobranca.gerandoCartao()"
            (click)="cobranca.cadastrarCartao()"
            data-cadastrar-cartao
          >
            Cadastrar cartão
          </button>
          @if (cobranca.linkDoCartao(); as l) {
            <p data-link-do-cartao>
              @if (cobranca.cartaoAbriu()) {
                A página do cartão abriu em outra aba.
                <a class="cliente-link" [href]="l" target="_blank" rel="noopener noreferrer">Abrir de novo</a>
              } @else {
                Não foi possível abrir a página do cartão em outra aba (o navegador pode ter bloqueado).
                <a class="cliente-link" [href]="l" target="_blank" rel="noopener noreferrer" data-abrir-o-cartao>Abrir a página do cartão</a>
              }
            </p>
          }
          @if (cobranca.erroDoCartao(); as e) {
            <p class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-do-cartao>{{ e }}</p>
          }
        } @else if (t.cartaoConfirmado) {
          <p data-cartao-confirmado>Cartão cadastrado.</p>
        }
        @if (t.cobrancaAtiva === false) {
          <p data-cobranca-nao-ativada>
            A cobrança ainda não foi ativada. A gente fala com você antes do fim do teste.
          </p>
        } @else if (t.primeiraCobranca; as c) {
          <p data-primeira-cobranca>
            A primeira cobrança é em {{ c.dia }}, de {{ c.valor }}.
          </p>
          @if (t.parcelado) {
            <p data-parcelado-no-teste>
              Se você pagar a fatura da 1ª parcela antes do vencimento, a compra no cartão é feita no dia do pagamento, e os 7 dias para desistir contam desse dia.
            </p>
          }
        }
      </section>
    }

    <section class="otz-card" aria-labelledby="plano-uso" data-uso>
      <h2 class="otz-secao__titulo" id="plano-uso">Uso da IA neste mês</h2>
      @if (usoService.uso(); as u) {
        <p class="cliente-destaque__frase" data-uso-linha>
          <strong data-uso-numero
            ><span data-respostas>{{ milhar(u.respostas_da_ia) }}</span
            >@if (u.franquia !== null) {
              <span data-franquia> de {{ milhar(u.franquia) }}</span>
            }</strong
          >{{ ' ' }}<span data-mes>respostas da IA usadas em {{ nomeDoMes() }}</span>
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

    @if (veAssinatura() && cobranca.dados()) {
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
            @if (parcelado(c); as p) {
              <dt>Valor</dt>
              <dd data-valor data-parcelado>{{ p }}</dd>
            } @else if (c.valor_centavos) {
              <dt>Valor</dt>
              <dd data-valor>{{ reais(c.valor_centavos) }}</dd>
            }
            @if (c.proximo_vencimento && c.cobranca_ativa !== false) {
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
        }
      </section>
    } @else if (veAssinatura() && cobranca.semAssinatura()) {
      <section class="otz-card" aria-labelledby="plano-assinatura" data-assinatura data-sem-assinatura>
        <h2 class="otz-secao__titulo" id="plano-assinatura">Minha assinatura</h2>
        <p>Seu plano ainda não foi ativado.
          @if (painel.painel()?.suporte; as s) {
            <a class="cliente-link" [href]="s.link" target="_blank" rel="noopener noreferrer" data-sem-assinatura-fale>Fale com a gente.</a>
          } @else {
            Fale com a gente.
          }
        </p>
      </section>
    }

    @if (notaFiscal(); as nota) {
      <section class="otz-card" aria-labelledby="plano-nota" data-nota-fiscal>
        <h2 class="otz-secao__titulo" id="plano-nota">Nota fiscal</h2>
        @if (nota.completo) {
          <p data-nota-linha>
            Nota fiscal em nome de {{ nota.nome }}, {{ nota.documento }}.
            @if (!painel.painel()?.ver_como) {
              <a class="cliente-link" routerLink="/cliente/conta" data-nota-alterar>Alterar</a>
            }
          </p>
        } @else {
          <p data-nota-linha>
            Faltam dados para a sua nota fiscal.
            @if (!painel.painel()?.ver_como) {
              <a class="cliente-link" routerLink="/cliente/conta" data-nota-completar>Completar em Minha conta</a>
            }
          </p>
        }
      </section>
    }

    <section class="otz-card" aria-labelledby="plano-ajuda" data-fale-com-a-gente>
      <h2 class="otz-secao__titulo" id="plano-ajuda">Precisa mudar algo no plano?</h2>
      <p>Para cancelar, mudar de plano ou trocar a forma de pagamento, fale com a gente.</p>
      @if (painel.painel()?.suporte; as s) {
        <a class="cliente-link" [href]="s.link" target="_blank" rel="noopener noreferrer" data-fale-link
          >Fale com a gente</a
        >
      }
    </section>
  `,
})
export class PlanoPage {
  protected readonly usoService = inject(UsoService);
  protected readonly cobranca = inject(FaixaDaCobrancaService);
  protected readonly painel = inject(PainelDoClienteService);
  private readonly dadosCadastrais = inject(DadosCadastraisService);

  // Spec D, D2.9: a linha da nota fiscal, só para quem recebe a ficha inteira (o responsável); no "Ver como" fica a leitura
  protected readonly notaFiscal = computed(() => {
    const v = this.dadosCadastrais.visao();
    if (!v || v.completo === undefined) return null;
    return {
      completo: v.completo,
      nome: v.dados.nome_legal ?? '',
      documento: documentoEscondido(v.dados.documento),
    };
  });

  // Plano e valor são do responsável; no "Ver como" a equipe vê o mesmo que ele vê, só para ler (spec X, lote 2, DXL2.6)
  protected readonly veAssinatura = computed(() => {
    const p = this.painel.painel();
    return !!p && (p.responsavel || !!p.ver_como);
  });

  protected readonly textoAlto = TEXTO_DO_USO_ALTO;

  // "3.000", com ponto de milhar (W1)
  protected milhar(n: number): string {
    return n.toLocaleString('pt-BR');
  }

  protected reais(centavos: number): string {
    return (centavos / 100).toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' });
  }

  // Spec AS (DAS.4): o anual em parcelas no cartão ("12x de R$ 237,00 no cartão"); nulo nas outras periodicidades
  protected parcelado(c: Cobranca): string | null {
    return c.periodicidade === 'anual_parcelado' && c.parcelas && c.parcela_centavos
      ? `${c.parcelas}x de ${this.reais(c.parcela_centavos)} no cartão`
      : null;
  }

  protected dia(iso: string): string {
    const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(iso);
    return m ? `${m[3]}/${m[2]}/${m[1]}` : iso;
  }
  protected readonly textoLimite = TEXTO_DO_LIMITE;
  // W3: o primeiro cartão de quem está em teste. O teste padrão dura 30 dias e teste_ate é o último (início + 29). A data e o valor da primeira
  // cobrança vêm do próprio /api/conta/cobranca (proximo_vencimento e valor_centavos, só para o responsável): sem eles, a frase não aparece.
  protected readonly teste = computed(() => {
    const c = this.cobranca.dados();
    const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(c?.teste_ate ?? '');
    if (c?.estado !== 'teste' || !m) return null;
    const hoje = new Date();
    const fim = Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
    const agora = Date.UTC(hoje.getFullYear(), hoje.getMonth(), hoje.getDate());
    const restantes = Math.round((fim - agora) / 86_400_000);
    // Teste estendido (mais de 30 dias a correr): não dá para dizer "dia X de 30"
    const dia = restantes > 29 ? null : Math.min(30, Math.max(1, 30 - restantes));
    // Sem a assinatura ligada no Asaas a data é só um cálculo: não se diz "primeira cobrança" (spec X, lote 2)
    const primeiraCobranca =
      c.cobranca_ativa === true && c.proximo_vencimento && c.valor_centavos
        ? { dia: this.dia(c.proximo_vencimento), valor: this.reais(c.valor_centavos) }
        : null;
    return {
      dia,
      total: 30,
      termina: this.dia(c.teste_ate!).slice(0, 5),
      plano: c.plano ?? null,
      valor: c.valor_centavos ? this.reais(c.valor_centavos) : null,
      cobrancaAtiva: c.cobranca_ativa,
      primeiraCobranca,
      parcelado: this.parcelado(c),
      // O botão é do responsável (no "Ver como" a equipe só lê) e só na mensal ainda não ligada
      podeCadastrarCartao: c.pode_cadastrar_cartao === true && !this.painel.painel()?.ver_como,
      cartaoConfirmado: c.cartao_confirmado === true,
    };
  });
  protected readonly mes = computed(() => mesPorExtenso(this.usoService.uso()?.mes ?? ''));
  // Q1 (A5): a frase do uso diz só o mês ("em novembro"), sem o ano
  protected readonly nomeDoMes = computed(() => this.mes().split(' de ')[0]);
  // A barra nunca passa da franquia (o uso pode passar dela: a franquia só informa)
  protected readonly barra = computed(() => {
    const u = this.usoService.uso();
    return u?.franquia ? Math.min(u.respostas_da_ia, u.franquia) : 0;
  });

  constructor() {
    this.usoService.carregar();
    this.cobranca.carregar();
    this.dadosCadastrais.carregar();
  }
}
