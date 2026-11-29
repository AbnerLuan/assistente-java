import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { DadosCadastraisDaEquipe } from '../core/api';
import { mensagemErro } from '../shared/erro';
import { CobrancaDaEquipeService, FichaDaCobranca, dia, reais } from './cobranca.service';
import { EquipeService } from './equipe.service';
import { SeloDadosIncompletosComponent } from './selo-dados-incompletos';

// Spec A, A1 e A2: a tela "Cobrança" do cliente (só a equipe; o servidor responde 403 "master" aos demais). Mostra o estado, o teste, as condições vigentes e encerradas, o valor de hoje e
// do próximo vencimento, as cobranças e o histórico de eventos, e dá as ações com motivo (cortesia, baixa manual, suspender, reativar, cancelar, ligar no Asaas, sincronizar).
@Component({
  selector: 'app-cobranca-do-cliente-page',
  imports: [RouterLink, SeloDadosIncompletosComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .cobranca__acoes {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-sm);
      align-items: center;
    }
    .cobranca__lista {
      list-style: none;
      margin: 0;
      padding: 0;
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-xs);
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Cobrança do cliente {{ clienteId }}</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          <a routerLink="/equipe/clientes">Voltar para a lista de clientes</a>
          <app-selo-dados-incompletos [faltando]="dados()?.faltando" />
        </p>
      </div>
    </header>

    @if (erro()) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro>
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
      </div>
    }
    @if (ok()) {
      <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-ok>
        <i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ ok() }}</span>
      </div>
    }

    @if (ficha(); as f) {
      @if (f.assinatura; as a) {
        <section class="otz-card" aria-labelledby="cob-assinatura" data-assinatura>
          <h2 class="otz-secao__titulo" id="cob-assinatura">Assinatura</h2>
          <dl class="ficha__dl">
            <div><dt>Estado</dt><dd data-estado>{{ a.estado }}@if (a.cortesia) { (cortesia) }</dd></div>
            <div><dt>Plano</dt><dd>{{ a.plano_nome }} · {{ a.periodicidade }}</dd></div>
            <div><dt>Teste até</dt><dd>{{ dia(a.teste_ate) }}</dd></div>
            <div><dt>Valor hoje</dt><dd data-valor-hoje>{{ reais(a.valor_hoje_centavos) }}</dd></div>
            <div><dt>Próximo vencimento</dt><dd data-proximo>{{ dia(a.proximo_vencimento) }} · {{ reais(a.valor_proximo_vencimento_centavos) }}</dd></div>
            @if (a.dias_de_atraso > 0) {
              <div><dt>Dias de atraso</dt><dd>{{ a.dias_de_atraso }}</dd></div>
            }
            @if (a.cancelar_em) {
              <div><dt>Cancela em</dt><dd>{{ dia(a.cancelar_em) }}</dd></div>
            }
            <div><dt>Asaas</dt><dd data-asaas>{{ a.ligada_no_asaas ? 'ligada (' + a.forma + ')' : 'não ligada' }}</dd></div>
          </dl>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="cob-motivo">Motivo (3 a 500 caracteres, para suspender, reativar, cancelar, baixa e cortesia)</label>
            <input class="otz-campo__controle" id="cob-motivo" maxlength="500" autocomplete="off" [value]="motivo()" (input)="motivo.set(valorDe($event))" />
          </div>
          <div class="cobranca__acoes">
            @if (a.estado !== 'suspensa' && a.estado !== 'cancelada') {
              <button class="otz-botao otz-botao--secundario" type="button" data-suspender (click)="agir('suspender')">Suspender</button>
            }
            @if (a.estado === 'suspensa' && a.suspensa_por === 'equipe') {
              <button class="otz-botao" type="button" data-reativar (click)="agir('reativar')">Reativar</button>
            }
            @if (a.estado !== 'cancelada') {
              <button class="otz-botao otz-botao--secundario" type="button" data-cancelar-fim (click)="cancelar('fim_do_periodo')">Cancelar no fim do período</button>
              <button class="otz-botao otz-botao--secundario" type="button" data-cancelar-agora (click)="cancelar('agora')">Cancelar agora</button>
              <button class="otz-botao otz-botao--secundario" type="button" data-cortesia (click)="cortesia()">Dar cortesia (até o fim do teste)</button>
            }
            @if (!a.ligada_no_asaas && a.estado !== 'cancelada') {
              <button class="otz-botao" type="button" data-ligar-cartao (click)="ligar('cartao')">Ligar no Asaas (cartão)</button>
              <button class="otz-botao otz-botao--secundario" type="button" data-ligar-boleto (click)="ligar('boleto')">Ligar no Asaas (boleto)</button>
            }
            @if (a.ligada_no_asaas) {
              <button class="otz-botao otz-botao--secundario" type="button" data-sincronizar (click)="sincronizar()">Sincronizar</button>
            }
          </div>
          @if (f.cortesias_no_mes >= 3) {
            <p class="otz-campo__ajuda" data-aviso-cortesias>Já foram {{ f.cortesias_no_mes }} cortesias neste mês (o combinado é no máximo 3; só um aviso).</p>
          }
        </section>

        <section class="otz-card" aria-labelledby="cob-condicoes" data-condicoes>
          <h2 class="otz-secao__titulo" id="cob-condicoes">Condições comerciais</h2>
          @if (f.condicoes.length) {
            <ul class="cobranca__lista">
              @for (c of f.condicoes; track c.id) {
                <li>
                  {{ c.tipo }}@if (c.valor !== null) { · {{ c.valor }} } · {{ dia(c.inicio) }} a {{ c.fim ? dia(c.fim) : 'sem prazo' }} · {{ c.motivo }}
                  @if (c.encerrada_em) { · encerrada ({{ c.motivo_do_encerramento }}) }
                  @else { <button class="otz-botao otz-botao--secundario" type="button" (click)="encerrar(c.id)">Encerrar</button> }
                </li>
              }
            </ul>
          } @else {
            <p>Nenhuma condição.</p>
          }
        </section>

        <section class="otz-card" aria-labelledby="cob-pagamentos" data-pagamentos>
          <h2 class="otz-secao__titulo" id="cob-pagamentos">Cobranças</h2>
          @if (f.pagamentos.length) {
            <ul class="cobranca__lista">
              @for (p of f.pagamentos; track p.id) {
                <li>{{ dia(p.vencimento) }} · {{ reais(p.valor_centavos) }} · {{ p.forma }} · {{ p.estado }}@if (p.baixa_manual_motivo) { · {{ p.baixa_manual_motivo }} }</li>
              }
            </ul>
          } @else {
            <p>Nenhuma cobrança gerada.</p>
          }
          <h3 class="otz-secao__titulo">Baixa manual (Pix direto)</h3>
          <div class="cobranca__acoes">
            <input class="otz-campo__controle" aria-label="Valor em centavos" inputmode="numeric" placeholder="Valor em centavos" [value]="valorBaixa()" (input)="valorBaixa.set(valorDe($event))" />
            <input class="otz-campo__controle" aria-label="Vencimento" type="date" [value]="vencimentoBaixa()" (input)="vencimentoBaixa.set(valorDe($event))" />
            <input class="otz-campo__controle" aria-label="Pago em" type="date" [value]="pagoEmBaixa()" (input)="pagoEmBaixa.set(valorDe($event))" />
            <button class="otz-botao" type="button" data-baixa (click)="baixa()">Registrar baixa</button>
          </div>
        </section>

        <section class="otz-card" aria-labelledby="cob-eventos" data-eventos>
          <h2 class="otz-secao__titulo" id="cob-eventos">Histórico</h2>
          <ul class="cobranca__lista">
            @for (e of f.eventos; track e.id) {
              <li>{{ e.em }} · {{ e.acao }} · {{ e.de }} → {{ e.para }} · {{ e.origem }}@if (e.membro) { · {{ e.membro }} }@if (e.motivo) { · {{ e.motivo }} }</li>
            }
          </ul>
        </section>
      } @else {
        <section class="otz-card" aria-labelledby="cob-nova" data-sem-assinatura>
          <h2 class="otz-secao__titulo" id="cob-nova">Sem assinatura</h2>
          <p>Este cliente ainda não tem assinatura: a cobrança nunca o toca. Crie a assinatura para começar o teste.</p>
          <div class="cobranca__acoes">
            <input class="otz-campo__controle" aria-label="Plano" placeholder="Código do plano" [value]="plano()" (input)="plano.set(valorDe($event))" />
            <select class="otz-campo__controle" aria-label="Periodicidade" (change)="periodicidade.set(valorDe($event))">
              <option value="mensal" selected>Mensal</option>
              <option value="anual">Anual</option>
            </select>
            <input class="otz-campo__controle" aria-label="Teste até" type="date" [value]="testeAte()" (input)="testeAte.set(valorDe($event))" />
            <button class="otz-botao" type="button" data-criar-assinatura (click)="criar()">Criar assinatura</button>
          </div>
        </section>
      }
    } @else if (!erro()) {
      <p data-carregando>Carregando…</p>
    }
  `,
})
export class CobrancaDoClientePage {
  private readonly servico = inject(CobrancaDaEquipeService);
  private readonly equipe = inject(EquipeService);
  protected readonly clienteId = Number(inject(ActivatedRoute).snapshot.paramMap.get('id'));

  protected readonly ficha = signal<FichaDaCobranca | null>(null);
  // Spec D, D3: só para o selo "Dados incompletos"; se a leitura falhar, a cobrança segue sem o selo
  protected readonly dados = signal<DadosCadastraisDaEquipe | null>(null);
  protected readonly erro = signal('');
  protected readonly ok = signal('');
  protected readonly motivo = signal('');
  protected readonly plano = signal('estetica-essencial');
  protected readonly periodicidade = signal('mensal');
  protected readonly testeAte = signal('');
  protected readonly valorBaixa = signal('');
  protected readonly vencimentoBaixa = signal('');
  protected readonly pagoEmBaixa = signal('');
  protected readonly dia = dia;
  protected readonly reais = reais;
  protected readonly motivoValido = computed(() => this.motivo().trim().length >= 3 && this.motivo().trim().length <= 500);

  constructor() {
    this.carregar();
    this.equipe.dadosCadastrais(this.clienteId).subscribe({ next: (d) => this.dados.set(d), error: () => this.dados.set(null) });
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement | HTMLSelectElement).value;
  }

  private carregar(): void {
    this.servico.ficha(this.clienteId).subscribe({
      next: (f) => this.ficha.set(f),
      error: (e: unknown) => this.erro.set(mensagemErro(e, 'Não foi possível ler a cobrança.')),
    });
  }

  private feito(texto: string): { next: () => void; error: (e: unknown) => void } {
    return {
      next: () => {
        this.erro.set('');
        this.ok.set(texto);
        this.carregar();
      },
      error: (e: unknown) => {
        this.ok.set('');
        this.erro.set(mensagemErro(e, 'A ação não foi feita.'));
      },
    };
  }

  private exigirMotivo(): boolean {
    if (this.motivoValido()) return true;
    this.erro.set('Informe o motivo (3 a 500 caracteres).');
    return false;
  }

  protected criar(): void {
    if (!this.testeAte()) {
      this.erro.set('Informe até quando vai o teste.');
      return;
    }
    this.servico.criarAssinatura(this.clienteId, this.plano().trim(), this.periodicidade(), this.testeAte()).subscribe(this.feito('Assinatura criada.'));
  }

  protected agir(acao: 'suspender' | 'reativar'): void {
    if (this.exigirMotivo()) this.servico.acao(this.clienteId, acao, this.motivo().trim()).subscribe(this.feito('Feito.'));
  }

  protected cancelar(quando: 'agora' | 'fim_do_periodo'): void {
    if (this.exigirMotivo()) this.servico.cancelar(this.clienteId, this.motivo().trim(), quando).subscribe(this.feito('Cancelamento registrado.'));
  }

  protected cortesia(): void {
    if (this.exigirMotivo()) this.servico.criarCondicao(this.clienteId, { tipo: 'cortesia', motivo: this.motivo().trim() }).subscribe(this.feito('Cortesia dada.'));
  }

  protected encerrar(condicao: number): void {
    if (this.exigirMotivo()) this.servico.encerrarCondicao(this.clienteId, condicao, this.motivo().trim()).subscribe(this.feito('Condição encerrada.'));
  }

  protected baixa(): void {
    const valor = Number(this.valorBaixa());
    if (!Number.isInteger(valor) || valor <= 0 || !this.vencimentoBaixa() || !this.pagoEmBaixa()) {
      this.erro.set('Informe o valor em centavos, o vencimento e a data do pagamento.');
      return;
    }
    if (this.exigirMotivo()) this.servico.baixaManual(this.clienteId, valor, this.vencimentoBaixa(), this.pagoEmBaixa(), this.motivo().trim()).subscribe(this.feito('Baixa registrada.'));
  }

  protected ligar(forma: 'cartao' | 'boleto'): void {
    this.servico.ligarNoAsaas(this.clienteId, forma).subscribe(this.feito('Cobrança ligada no Asaas.'));
  }

  protected sincronizar(): void {
    this.servico.sincronizar(this.clienteId).subscribe(this.feito('Sincronizado com o Asaas.'));
  }
}
