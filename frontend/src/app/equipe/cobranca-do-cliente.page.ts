import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { DadosCadastraisDaEquipe } from '../core/api';
import { mensagemErro } from '../shared/erro';
import { mensagemDaCobranca } from '../shared/mensagens-da-cobranca';
import { CobrancaDaEquipeService, FichaDaCobranca, PlanoDaEquipe, dia, nomeDaPeriodicidade, reais } from './cobranca.service';
import { ConfirmacaoComMotivo } from './confirmacao-com-motivo';
import { centavosDeReais, reaisDeCentavos } from './dinheiro';
import { EquipeService } from './equipe.service';
import { SeloDadosIncompletosComponent } from './selo-dados-incompletos';
import { ID_DA_INSTALACAO, nomeDoCliente } from '../core/nome-do-cliente';

// Spec A, A1 e A2: a tela "Cobrança" do cliente (só a equipe; o servidor responde 403 "master" aos demais). Mostra o estado, o teste, as condições vigentes e encerradas, o valor de hoje e
// do próximo vencimento, as cobranças e o histórico de eventos, e dá as ações com motivo (cortesia, baixa manual, suspender, reativar, cancelar, ligar no Asaas, sincronizar).
@Component({
  selector: 'app-cobranca-do-cliente-page',
  imports: [RouterLink, ConfirmacaoComMotivo, SeloDadosIncompletosComponent],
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
    .cobranca__form {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-md);
      max-width: 26.25rem;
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
        <h1 class="otz-cabecalho-pagina__titulo">{{ nome() ? 'Cobrança de ' + nome() : 'Cobrança do cliente' }}</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          <a routerLink="/equipe/clientes">Voltar para a lista de clientes</a>
          <app-selo-dados-incompletos [faltando]="demonstracao ? null : dados()?.faltando" />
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
            <div><dt>Plano</dt><dd data-periodicidade>{{ a.plano_nome }} · {{ nomePeriodicidade(a.periodicidade) }}</dd></div>
            @if (a.conta_de_teste) {
              <div><dt>Teste até</dt><dd data-conta-de-teste>Não vence: conta de teste</dd></div>
            } @else {
              <div><dt>Teste até</dt><dd>{{ dia(a.teste_ate) }}</dd></div>
            }
            <div><dt>Valor hoje</dt><dd data-valor-hoje>{{ reais(a.valor_hoje_centavos) }}</dd></div>
            <div><dt>Próximo vencimento</dt><dd data-proximo>{{ dia(a.proximo_vencimento) }} · {{ reais(a.valor_proximo_vencimento_centavos) }}</dd></div>
            @if (a.dias_de_atraso > 0) {
              <div><dt>Dias de atraso</dt><dd>{{ a.dias_de_atraso }}</dd></div>
            }
            @if (a.cancelar_em) {
              <div><dt>Cancela em</dt><dd>{{ dia(a.cancelar_em) }}</dd></div>
            }
            <div><dt>Asaas</dt><dd data-asaas>{{ a.ligada_no_asaas ? 'ligada (' + a.forma + ')' : 'não ligada' }}</dd></div>
            @if (a.cartao_confirmado) {
              <div><dt>Cartão</dt><dd data-cartao-confirmado>cartão confirmado</dd></div>
            }
            @if (a.fim_do_periodo) {
              <div><dt>Fim do período</dt><dd data-fim-do-periodo>{{ dia(a.fim_do_periodo) }}</dd></div>
            }
          </dl>
          @if (linkDaFatura(); as l) {
            <p data-link-da-fatura>
              Link da fatura (para mandar ao cliente):
              <a [href]="l" target="_blank" rel="noopener noreferrer">{{ l }}</a>
              <button class="otz-botao otz-botao--secundario" type="button" data-copiar-fatura (click)="copiar(l)">Copiar</button>
            </p>
          }
          @if (linkDoCartao(); as l) {
            <p data-link-do-cartao>
              Link do cartão (vale até {{ validadeDoLink() }}; nada é cobrado no ato):
              <a [href]="l" target="_blank" rel="noopener noreferrer">{{ l }}</a>
              <button class="otz-botao otz-botao--secundario" type="button" data-copiar-cartao (click)="copiar(l)">Copiar</button>
            </p>
          }
          <div class="cobranca__acoes">
            @if (a.estado !== 'suspensa' && a.estado !== 'cancelada') {
              <button class="otz-botao otz-botao--secundario" type="button" data-suspender (click)="pedirAgir('suspender')">Suspender</button>
            }
            @if (a.estado === 'suspensa' && a.suspensa_por === 'equipe') {
              <button class="otz-botao" type="button" data-reativar (click)="pedirAgir('reativar')">Reativar</button>
            }
            @if (a.estado !== 'cancelada') {
              <button class="otz-botao otz-botao--secundario" type="button" data-cancelar-fim (click)="pedirCancelar('fim_do_periodo')">Cancelar no fim do período</button>
              <button class="otz-botao otz-botao--perigo" type="button" data-cancelar-agora (click)="pedirCancelar('agora')">Cancelar agora</button>
              <button class="otz-botao otz-botao--secundario" type="button" data-cortesia (click)="pedirCortesia()">Dar cortesia (até o fim do teste)</button>
            }
            @if (!a.ligada_no_asaas && a.estado !== 'cancelada') {
              <button class="otz-botao" type="button" data-ligar-cartao (click)="ligar('cartao')">
                {{ a.periodicidade === 'anual_parcelado' ? 'Ligar o anual 12x no cartão' : 'Ligar no Asaas (cartão)' }}
              </button>
              @if (a.periodicidade !== 'anual_parcelado') {
                <button class="otz-botao otz-botao--secundario" type="button" data-ligar-boleto (click)="ligar('boleto')">Ligar no Asaas (boleto)</button>
              }
              @if (a.periodicidade === 'mensal') {
                <button class="otz-botao otz-botao--secundario" type="button" data-gerar-link-do-cartao (click)="gerarLinkDoCartao()">Gerar link do cartão</button>
              }
            }
            @if (a.periodicidade === 'anual_parcelado' && a.ligada_no_asaas && a.estado !== 'cancelada' && renovacaoAberta(a.renovacao_em)) {
              <button class="otz-botao" type="button" data-renovar-anual (click)="ligar('cartao')">Renovar o anual 12x (novo parcelamento)</button>
            }
            @if (a.ligada_no_asaas) {
              <button class="otz-botao otz-botao--secundario" type="button" data-sincronizar (click)="sincronizar()">Sincronizar</button>
            }
          </div>
          @if (a.estado === 'teste' && !a.ligada_no_asaas) {
            <div class="cobranca__acoes" data-trocar-periodicidade>
              <label class="otz-campo__rotulo" for="troca-periodicidade">Periodicidade</label>
              <select class="otz-campo__controle" id="troca-periodicidade" (change)="periodicidadeNova.set(valorDe($event))">
                <option value="mensal" [selected]="a.periodicidade === 'mensal'">Mensal</option>
                <option value="anual" [selected]="a.periodicidade === 'anual'">Anual</option>
                <option value="anual_parcelado" [selected]="a.periodicidade === 'anual_parcelado'">Anual 12x no cartão</option>
              </select>
              <button class="otz-botao otz-botao--secundario" type="button" data-trocar (click)="trocar(a.periodicidade)">Trocar</button>
            </div>
          }
          @if (pendente(); as c) {
            @if (c.onde === 'assinatura') {
            @for (x of [c]; track x.id) {
              <app-confirmacao-com-motivo [titulo]="x.titulo" [mensagem]="x.mensagem" [rotulo]="x.rotulo" [perigo]="x.perigo" (confirmada)="confirmar($event)" (cancelada)="pendente.set(null)" />
            }
            }
          }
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
                  @else { <button class="otz-botao otz-botao--secundario" type="button" (click)="pedirEncerrar(c.id)">Encerrar</button> }
                </li>
              }
            </ul>
          } @else {
            <p>Nenhuma condição.</p>
          }
          @if (pendente(); as c) {
            @if (c.onde === 'condicoes') {
            @for (x of [c]; track x.id) {
              <app-confirmacao-com-motivo [titulo]="x.titulo" [mensagem]="x.mensagem" [rotulo]="x.rotulo" [perigo]="x.perigo" (confirmada)="confirmar($event)" (cancelada)="pendente.set(null)" />
            }
            }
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
          <div class="cobranca__form">
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="baixa-valor">Valor (em reais)</label>
              <input class="otz-campo__controle" id="baixa-valor" data-baixa-valor inputmode="decimal" autocomplete="off" placeholder="R$ 297,00" [value]="valorBaixa()" (input)="valorBaixa.set(valorDe($event))" (blur)="arrumarBaixa()" />
            </div>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="baixa-vencimento">Vencimento</label>
              <input class="otz-campo__controle" id="baixa-vencimento" type="date" [value]="vencimentoBaixa()" (input)="vencimentoBaixa.set(valorDe($event))" />
            </div>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="baixa-pago-em">Pago em</label>
              <input class="otz-campo__controle" id="baixa-pago-em" type="date" [value]="pagoEmBaixa()" (input)="pagoEmBaixa.set(valorDe($event))" />
            </div>
            <div><button class="otz-botao" type="button" data-baixa (click)="pedirBaixa()">Registrar baixa</button></div>
          </div>
          @if (pendente(); as c) {
            @if (c.onde === 'pagamentos') {
            @for (x of [c]; track x.id) {
              <app-confirmacao-com-motivo [titulo]="x.titulo" [mensagem]="x.mensagem" [rotulo]="x.rotulo" [perigo]="x.perigo" (confirmada)="confirmar($event)" (cancelada)="pendente.set(null)" />
            }
            }
          }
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
          <h2 class="otz-secao__titulo" id="cob-nova">{{ demonstracao ? 'Conta de demonstração' : 'Sem assinatura' }}</h2>
          @if (demonstracao) {
            <p data-demonstracao-sem-cobranca>Conta de demonstração: sem cobrança</p>
          } @else {
            <p>Este cliente ainda não tem assinatura: a cobrança nunca o toca. Crie a assinatura para começar o teste.</p>
          }
          <div class="cobranca__form">
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="nova-plano">Plano</label>
              <select class="otz-campo__controle" id="nova-plano" data-plano (change)="plano.set(valorDe($event))">
                @for (p of planos(); track p.codigo) {
                  <option [value]="p.codigo" [selected]="p.codigo === plano()">{{ p.nome }}</option>
                }
              </select>
            </div>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="nova-periodicidade">Periodicidade</label>
              <select class="otz-campo__controle" id="nova-periodicidade" (change)="periodicidade.set(valorDe($event))">
                <option value="mensal" selected>Mensal</option>
                <option value="anual">Anual</option>
                <option value="anual_parcelado">Anual 12x no cartão</option>
              </select>
            </div>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="nova-teste">Fim do teste (o teste vai até esta data)</label>
              <input class="otz-campo__controle" id="nova-teste" type="date" [value]="testeAte()" (input)="testeAte.set(valorDe($event))" />
            </div>
            <div><button class="otz-botao" type="button" data-criar-assinatura (click)="criar()">Criar assinatura</button></div>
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
  protected readonly demonstracao = this.clienteId === ID_DA_INSTALACAO;

  protected readonly ficha = signal<FichaDaCobranca | null>(null);
  // Spec D, D3: só para o selo "Dados incompletos"; se a leitura falhar, a cobrança segue sem o selo
  protected readonly dados = signal<DadosCadastraisDaEquipe | null>(null);
  protected readonly erro = signal('');
  protected readonly ok = signal('');
  protected readonly nome = signal('');
  protected readonly planos = signal<PlanoDaEquipe[]>([]);
  protected readonly pendente = signal<Pendencia | null>(null);
  protected readonly plano = signal('');
  protected readonly periodicidade = signal('mensal');
  protected readonly testeAte = signal('');
  protected readonly valorBaixa = signal('');
  protected readonly vencimentoBaixa = signal('');
  protected readonly pagoEmBaixa = signal('');
  protected readonly periodicidadeNova = signal('');
  protected readonly linkDoCartao = signal('');
  protected readonly validadeDoLink = signal('');
  protected readonly linkDaFatura = signal('');
  protected readonly dia = dia;
  protected readonly reais = reais;
  protected readonly nomePeriodicidade = nomeDaPeriodicidade;

  constructor() {
    this.carregar();
    // O nome no título: se a ficha do suporte não vier, o título fica sem o nome (a tela continua).
    this.equipe.ficha(this.clienteId).subscribe({ next: (f) => this.nome.set(nomeDoCliente(f.cliente)), error: () => undefined });
    this.equipe.dadosCadastrais(this.clienteId).subscribe({ next: (d) => this.dados.set(d), error: () => this.dados.set(null) });
    this.servico.planos().subscribe({
      next: (lista) => {
        const ativos = lista.filter((p) => p.ativo);
        this.planos.set(ativos);
        if (!this.plano() && ativos.length) this.plano.set(ativos[0].codigo);
      },
      error: () => undefined,
    });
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
        this.erro.set(mensagemDaCobranca(e, 'equipe', 'A ação não foi feita.'));
      },
    };
  }

  protected criar(): void {
    this.erro.set('');
    if (!this.plano()) {
      this.erro.set('Escolha o plano.');
      return;
    }
    if (!this.testeAte()) {
      this.erro.set('Informe até quando vai o teste.');
      return;
    }
    this.servico.criarAssinatura(this.clienteId, this.plano(), this.periodicidade(), this.testeAte()).subscribe(this.feito('Assinatura criada.'));
  }

  // R2: cada ação pede o motivo na própria confirmação.
  private pedir(onde: Onde, titulo: string, mensagem: string, rotulo: string, perigo: boolean, agir: (motivo: string) => void): void {
    this.erro.set('');
    this.ok.set('');
    this.pendente.set({ id: ++proximaPendencia, onde, titulo, mensagem, rotulo, perigo, agir });
  }

  protected confirmar(motivo: string): void {
    const c = this.pendente();
    this.pendente.set(null);
    c?.agir(motivo);
  }

  protected pedirAgir(acao: 'suspender' | 'reativar'): void {
    const suspender = acao === 'suspender';
    this.pedir('assinatura', suspender ? 'Suspender a assinatura' : 'Reativar a assinatura', '', suspender ? 'Suspender' : 'Reativar', false, (m) =>
      this.servico.acao(this.clienteId, acao, m).subscribe(this.feito('Feito.')),
    );
  }

  protected pedirCancelar(quando: 'agora' | 'fim_do_periodo'): void {
    const agora = quando === 'agora';
    this.pedir('assinatura', agora ? 'Cancelar a assinatura agora' : 'Cancelar no fim do período', agora ? 'O cancelamento vale já.' : 'A assinatura segue até o fim do período pago.', agora ? 'Cancelar agora' : 'Cancelar no fim do período', agora, (m) =>
      this.servico.cancelar(this.clienteId, m, quando).subscribe(this.feito('Cancelamento registrado.')),
    );
  }

  protected pedirCortesia(): void {
    this.pedir('assinatura', 'Dar cortesia', 'A cortesia vale até o fim do teste.', 'Dar cortesia', false, (m) =>
      this.servico.criarCondicao(this.clienteId, { tipo: 'cortesia', motivo: m }).subscribe(this.feito('Cortesia dada.')),
    );
  }

  protected pedirEncerrar(condicao: number): void {
    this.pedir('condicoes', 'Encerrar a condição', '', 'Encerrar', false, (m) => this.servico.encerrarCondicao(this.clienteId, condicao, m).subscribe(this.feito('Condição encerrada.')));
  }

  protected arrumarBaixa(): void {
    const c = centavosDeReais(this.valorBaixa());
    if (c !== null) this.valorBaixa.set(reaisDeCentavos(c));
  }

  protected pedirBaixa(): void {
    const centavos = centavosDeReais(this.valorBaixa());
    if (centavos === null || centavos <= 0 || !this.vencimentoBaixa() || !this.pagoEmBaixa()) {
      this.erro.set('Informe o valor em reais, o vencimento e a data do pagamento.');
      return;
    }
    const vencimento = this.vencimentoBaixa();
    const pagoEm = this.pagoEmBaixa();
    this.pedir('pagamentos', 'Registrar baixa manual', `Valor ${reaisDeCentavos(centavos)}, vencimento ${dia(vencimento)}, pago em ${dia(pagoEm)}.`, 'Registrar baixa', false, (m) =>
      this.servico.baixaManual(this.clienteId, centavos, vencimento, pagoEm, m).subscribe(this.feito('Baixa registrada.')),
    );
  }

  protected ligar(forma: 'cartao' | 'boleto'): void {
    this.linkDaFatura.set('');
    this.servico.ligarNoAsaas(this.clienteId, forma).subscribe({
      next: (r) => {
        // Spec AS: o link da fatura da 1ª cobrança (ou da 1ª parcela do anual em 12x) fica na tela para a equipe mandar ao cliente
        if (typeof r?.link_fatura === 'string' && r.link_fatura.startsWith('https://')) this.linkDaFatura.set(r.link_fatura);
        this.erro.set('');
        this.ok.set('Cobrança ligada no Asaas.');
        this.carregar();
      },
      error: (e: unknown) => {
        this.ok.set('');
        this.erro.set(mensagemDaCobranca(e, 'equipe', 'A ação não foi feita.'));
      },
    });
  }

  protected gerarLinkDoCartao(): void {
    this.servico.linkDoCartao(this.clienteId).subscribe({
      next: (r) => {
        this.erro.set('');
        this.ok.set('Link do cartão gerado.');
        this.linkDoCartao.set(r.link);
        this.validadeDoLink.set(new Date(r.expira_em).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' }));
        this.copiar(r.link);
      },
      error: (e: unknown) => {
        this.ok.set('');
        this.erro.set(mensagemDaCobranca(e, 'equipe', 'Não foi possível gerar o link do cartão.'));
      },
    });
  }

  protected copiar(texto: string): void {
    void navigator.clipboard?.writeText(texto).catch(() => undefined);
  }

  protected trocar(atual: string): void {
    const nova = this.periodicidadeNova() || atual;
    if (nova === atual) return;
    this.servico.trocarPeriodicidade(this.clienteId, nova).subscribe(this.feito('Periodicidade trocada.'));
  }

  // A renovação do anual em 12x abre 35 dias antes do fim do período (a equipe é avisada por e-mail)
  protected renovacaoAberta(renovacaoEm: string | null | undefined): boolean {
    const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(renovacaoEm ?? '');
    if (!m) return false;
    const hoje = new Date();
    return Date.UTC(hoje.getFullYear(), hoje.getMonth(), hoje.getDate()) >= Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
  }

  protected sincronizar(): void {
    this.servico.sincronizar(this.clienteId).subscribe(this.feito('Sincronizado com o Asaas.'));
  }
}

type Onde = 'assinatura' | 'condicoes' | 'pagamentos';

let proximaPendencia = 0;

interface Pendencia {
  id: number;
  onde: Onde;
  titulo: string;
  mensagem: string;
  rotulo: string;
  perigo: boolean;
  agir: (motivo: string) => void;
}
