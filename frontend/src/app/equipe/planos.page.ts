import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { mensagemErro } from '../shared/erro';
import { CobrancaDaEquipeService, PlanoDaEquipe, dia, reais } from './cobranca.service';
import { ConfirmacaoComMotivo } from './confirmacao-com-motivo';
import { centavosDeReais, reaisDeCentavos } from './dinheiro';

// O mesmo teto do servidor para a parcela do anual no cartão (R$ 100.000,00)
const PARCELA_MAXIMA_CENTAVOS = 10_000_000;

// Spec A, D15: "Planos e preços". As versões de preço com data, motivo e autor; o preço novo com a escolha do que acontece com as assinaturas existentes; ligar e desligar o plano.
// Nenhum preço mora no painel: tudo vem da API (o preço é do banco).
@Component({
  selector: 'app-planos-page',
  imports: [ConfirmacaoComMotivo],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .planos__linha {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-sm);
      align-items: center;
    }
    .planos__codigo {
      margin: 0;
      color: var(--otz-color-text-secondary);
      font: var(--otz-typography-caption);
    }
    .planos__tabela {
      margin-block: var(--otz-space-md);
    }
    /* Respiro entre o botão do bloco de cima e o título do de baixo */
    .planos__subtitulo {
      margin-top: var(--otz-space-lg);
    }
    /* O exemplo do campo fica embaixo dele, nunca dentro (não pode parecer um valor já preenchido) */
    [data-exemplo] {
      color: var(--otz-color-text-secondary);
      font: var(--otz-typography-caption);
    }
    .planos__novo {
      margin-top: var(--otz-space-md);
    }
    .planos__fim {
      margin-top: var(--otz-space-md);
      padding-top: var(--otz-space-md);
      border-top: var(--otz-border-width-thin) solid var(--otz-color-border-subtle);
    }
    .planos__form {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-md);
      max-width: 26.25rem;
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <h1 class="otz-cabecalho-pagina__titulo">Planos e preços</h1>
    </header>
    @if (erro()) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro><i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span></div>
    }
    @if (ok()) {
      <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-ok><i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ ok() }}</span></div>
    }
    @for (p of planos(); track p.codigo) {
      <section class="otz-card" [attr.data-plano]="p.codigo">
        <!-- Spec U5, U27 (CAU5.27.1): o nome e a situação no título; o identificador em texto pequeno, fora dele -->
        <div class="planos__linha">
          <h2 class="otz-secao__titulo">{{ p.nome }}</h2>
          <span class="otz-tag otz-tag--pequena" [class]="p.ativo ? 'otz-tag--concluido' : 'otz-tag--neutra'" data-situacao-plano>{{ p.ativo ? 'Ativo' : 'Inativo' }}</span>
        </div>
        <p class="planos__codigo" data-codigo>{{ p.codigo }}</p>
        <p data-vigentes>Vigente: mensal {{ reais(p.vigentes.mensal) }} · anual {{ reais(p.vigentes.anual) }}</p>
        <div class="otz-tabela-rolagem planos__tabela">
          <table class="otz-tabela" data-historico>
            <caption class="otz-sr-only">Histórico de preços de {{ p.nome }}</caption>
            <thead>
              <tr>
                <th scope="col">Periodicidade</th>
                <th scope="col" class="otz-num">Valor</th>
                <th scope="col">Desde</th>
                <th scope="col">Vale para</th>
                <th scope="col">Motivo</th>
              </tr>
            </thead>
            <tbody>
              @for (v of p.precos; track v.id) {
                <tr data-versao>
                  <td>{{ v.periodicidade }}</td>
                  <td class="otz-num">{{ reais(v.valor_centavos) }}</td>
                  <td>{{ dia(v.vigente_desde) }}</td>
                  <td>{{ valeParaDe(v.aplicacao, v.dias_para_existentes) }}</td>
                  <td>{{ v.motivo }}@if (v.criado_por) { · {{ v.criado_por }} }</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
        <h3 class="otz-secao__titulo planos__subtitulo">Número de WhatsApp adicional</h3>
        <p class="otz-campo__ajuda" data-adicional-ajuda>Quanto custa cada número além do primeiro. Só fica cadastrado: a cobrança deste valor ainda é combinada à parte.</p>
        <div class="planos__form">
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="preco-adicional-{{ p.codigo }}">Preço por número adicional (em reais, vazio = não definido)</label>
            <input class="otz-campo__controle" id="preco-adicional-{{ p.codigo }}" data-adicional inputmode="decimal" autocomplete="off" aria-describedby="exemplo-adicional-{{ p.codigo }}" [value]="adicional(p)" (input)="mudarAdicional(p.codigo, valorDe($event))" />
            <span class="otz-campo__ajuda" id="exemplo-adicional-{{ p.codigo }}" data-exemplo>Exemplo: 97,00</span>
          </div>
          <div>
            <button class="otz-botao" type="button" data-salvar-adicional (click)="pedirAdicional(p)">Salvar o preço do número adicional</button>
          </div>
        </div>
        <h3 class="otz-secao__titulo planos__subtitulo">Anual no cartão</h3>
        <p class="otz-campo__ajuda" data-anual-ajuda>O mesmo plano anual, parcelado no cartão, ao lado do preço à vista. A equipe escolhe "Anual 12x no cartão" ao criar a assinatura do cliente.</p>
        @if (resumoDoAnual(p); as resumo) {
          <p data-anual-resumo>{{ resumo }}</p>
        }
        <div class="planos__form">
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="anual-parcelas-{{ p.codigo }}">Número de parcelas (2 a 24, vazio = sem anual no cartão)</label>
            <input class="otz-campo__controle" id="anual-parcelas-{{ p.codigo }}" data-anual-parcelas inputmode="numeric" autocomplete="off" aria-describedby="exemplo-anual-parcelas-{{ p.codigo }}" [value]="anualParcelas(p)" (input)="mudarAnual(p.codigo, 'parcelas', valorDe($event))" />
            <span class="otz-campo__ajuda" id="exemplo-anual-parcelas-{{ p.codigo }}" data-exemplo>Exemplo: 12</span>
          </div>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="anual-parcela-{{ p.codigo }}">Valor de cada parcela (em reais)</label>
            <input class="otz-campo__controle" id="anual-parcela-{{ p.codigo }}" data-anual-parcela inputmode="decimal" autocomplete="off" aria-describedby="exemplo-anual-parcela-{{ p.codigo }}" [value]="anualParcela(p)" (input)="mudarAnual(p.codigo, 'parcela', valorDe($event))" />
            <span class="otz-campo__ajuda" id="exemplo-anual-parcela-{{ p.codigo }}" data-exemplo>Exemplo: 237,00</span>
          </div>
          <div>
            <button class="otz-botao" type="button" data-salvar-anual (click)="pedirAnual(p)">Salvar o anual no cartão</button>
          </div>
        </div>
        <div class="planos__linha planos__novo">
          <button class="otz-botao otz-botao--secundario" type="button" data-abrir-preco-novo [attr.aria-expanded]="novoAberto(p.codigo)" (click)="alternarNovo(p.codigo)"><i class="pi pi-plus" aria-hidden="true"></i>Preço novo</button>
        </div>
        @if (novoAberto(p.codigo)) {
        <div class="planos__form planos__novo" data-preco-novo>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="preco-periodicidade-{{ p.codigo }}">Periodicidade</label>
            <select class="otz-campo__controle" id="preco-periodicidade-{{ p.codigo }}" (change)="mudar(p.codigo, 'periodicidade', valorDe($event))">
              <option value="mensal" [selected]="f(p.codigo).periodicidade === 'mensal'">Mensal</option>
              <option value="anual" [selected]="f(p.codigo).periodicidade === 'anual'">Anual</option>
            </select>
          </div>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="preco-valor-{{ p.codigo }}">Preço (em reais)</label>
            <input class="otz-campo__controle" id="preco-valor-{{ p.codigo }}" data-valor inputmode="decimal" autocomplete="off" aria-describedby="exemplo-preco-{{ p.codigo }}" [value]="f(p.codigo).valor" (input)="mudar(p.codigo, 'valor', valorDe($event))" (blur)="arrumarValor(p.codigo)" />
            <span class="otz-campo__ajuda" id="exemplo-preco-{{ p.codigo }}" data-exemplo>Exemplo: 297,00</span>
          </div>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="preco-desde-{{ p.codigo }}">Vale a partir de (vazio = hoje)</label>
            <input class="otz-campo__controle" id="preco-desde-{{ p.codigo }}" type="date" [value]="f(p.codigo).desde" (input)="mudar(p.codigo, 'desde', valorDe($event))" />
          </div>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="preco-aplicacao-{{ p.codigo }}">Assinaturas existentes</label>
            <select class="otz-campo__controle" id="preco-aplicacao-{{ p.codigo }}" (change)="mudar(p.codigo, 'aplicacao', valorDe($event))">
              <option value="novas" [selected]="f(p.codigo).aplicacao === 'novas'">Só as assinaturas novas</option>
              <option value="todas_em_dias" [selected]="f(p.codigo).aplicacao === 'todas_em_dias'">Todas, daqui a X dias (com aviso)</option>
              <option value="todas_agora" [selected]="f(p.codigo).aplicacao === 'todas_agora'">Todas, já no próximo vencimento</option>
            </select>
          </div>
          @if (f(p.codigo).aplicacao === 'todas_em_dias') {
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="preco-dias-{{ p.codigo }}">Dias de aviso (1 a 365)</label>
              <input class="otz-campo__controle" id="preco-dias-{{ p.codigo }}" inputmode="numeric" [value]="f(p.codigo).dias" (input)="mudar(p.codigo, 'dias', valorDe($event))" />
            </div>
          }
          <div>
            <button class="otz-botao" type="button" data-novo-preco (click)="pedirPreco(p)">Criar a versão</button>
          </div>
        </div>
        }
        <!-- Spec U5, U27: desligar (ou ligar) o plano fica no fim do cartão; a confirmação com motivo é a de sempre -->
        <div class="planos__linha planos__fim">
          <button class="otz-botao" [class.otz-botao--secundario]="!p.ativo" type="button" data-ligar [class.otz-botao--perigo]="p.ativo" (click)="pedirLigar(p)">{{ p.ativo ? 'Desligar o plano' : 'Ligar o plano' }}</button>
        </div>
        @if (pendente(); as c) {
          @if (c.plano === p.codigo) {
            @for (x of [c]; track x.id) {
              <app-confirmacao-com-motivo [titulo]="x.titulo" [mensagem]="x.mensagem" [rotulo]="x.rotulo" [perigo]="x.perigo" (confirmada)="confirmar($event)" (cancelada)="pendente.set(null)" />
            }
          }
        }
      </section>
    }
  `,
})
export class PlanosPage {
  private readonly servico = inject(CobrancaDaEquipeService);
  protected readonly planos = signal<PlanoDaEquipe[]>([]);
  protected readonly erro = signal('');
  protected readonly ok = signal('');
  protected readonly pendente = signal<Pendencia | null>(null);
  // O formulário de preço é de cada plano: o que se digita num não vai para o outro.
  private readonly formularios = signal<Record<string, FormularioDePreco>>({});
  // O preço do número adicional digitado em cada plano (o que ainda não foi tocado vem do servidor)
  private readonly adicionais = signal<Record<string, string>>({});
  // O anual no cartão digitado em cada plano (parcelas e valor da parcela); o que não foi tocado vem do servidor
  private readonly anuais = signal<Record<string, { parcelas?: string; parcela?: string }>>({});
  // Spec U5, U27: o formulário "Preço novo" fica atrás de um botão (um por plano)
  private readonly abertos = signal<Record<string, boolean>>({});
  protected readonly dia = dia;
  protected readonly reais = reais;

  constructor() {
    this.carregar();
  }

  protected novoAberto(codigo: string): boolean {
    return this.abertos()[codigo] === true;
  }

  protected alternarNovo(codigo: string): void {
    this.abertos.update((a) => ({ ...a, [codigo]: !a[codigo] }));
  }

  // "Vale para" da versão de preço: quem recebe o valor novo
  protected valeParaDe(aplicacao: string, dias: number | null | undefined): string {
    if (aplicacao === 'novas') return 'Só as assinaturas novas';
    if (aplicacao === 'todas_agora') return 'Todas, no próximo vencimento';
    if (aplicacao === 'todas_em_dias') return dias ? `Todas, daqui a ${dias} dias` : 'Todas, com aviso';
    return aplicacao;
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement | HTMLSelectElement).value;
  }

  private carregar(): void {
    this.servico.planos().subscribe({
      next: (p) => this.planos.set(p),
      error: (e: unknown) => this.erro.set(mensagemErro(e, 'Não foi possível ler os planos.')),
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

  protected f(codigo: string): FormularioDePreco {
    return this.formularios()[codigo] ?? { periodicidade: 'mensal', valor: '', desde: '', aplicacao: 'novas', dias: '' };
  }

  protected mudar(codigo: string, campo: keyof FormularioDePreco, valor: string): void {
    this.formularios.update((atual) => ({ ...atual, [codigo]: { ...this.f(codigo), [campo]: valor } }));
  }

  protected adicional(p: PlanoDaEquipe): string {
    const digitado = this.adicionais()[p.codigo];
    if (digitado !== undefined) return digitado;
    const centavos = p.preco_numero_adicional_centavos;
    return centavos === null || centavos === undefined ? '' : reaisDeCentavos(centavos);
  }

  protected anualParcelas(p: PlanoDaEquipe): string {
    return this.anuais()[p.codigo]?.parcelas ?? (p.anual_no_cartao ? String(p.anual_no_cartao.parcelas) : '');
  }

  protected anualParcela(p: PlanoDaEquipe): string {
    return this.anuais()[p.codigo]?.parcela ?? (p.anual_no_cartao ? reaisDeCentavos(p.anual_no_cartao.parcela_centavos) : '');
  }

  protected mudarAnual(codigo: string, campo: 'parcelas' | 'parcela', valor: string): void {
    this.anuais.update((a) => ({ ...a, [codigo]: { ...a[codigo], [campo]: valor } }));
  }

  // "Anual: à vista R$ 2.673,00 · 12x de R$ 237,00 no cartão (R$ 2.844,00)": as duas formas lado a lado, só o que está cadastrado
  protected resumoDoAnual(p: PlanoDaEquipe): string {
    const aVista = p.vigentes?.anual ?? null;
    const c = p.anual_no_cartao ?? null;
    const partes: string[] = [];
    if (aVista !== null) partes.push(`à vista ${reaisDeCentavos(aVista)}`);
    if (c) partes.push(`${c.parcelas}x de ${reaisDeCentavos(c.parcela_centavos)} no cartão (${reaisDeCentavos(c.total_centavos)})`);
    return partes.length ? `Anual: ${partes.join(' · ')}` : '';
  }

  // Spec X, lote 4, X16: só cadastra as parcelas e o valor de cada uma; vazio nos dois tira o anual no cartão
  protected pedirAnual(p: PlanoDaEquipe): void {
    this.erro.set('');
    this.ok.set('');
    const textoParcelas = this.anualParcelas(p).trim();
    const textoParcela = this.anualParcela(p).trim();
    let valor: { parcelas: number; parcela_centavos: number } | null = null;
    if (textoParcelas !== '' || textoParcela !== '') {
      const parcelas = /^\d+$/.test(textoParcelas) ? Number(textoParcelas) : NaN;
      const centavos = centavosDeReais(textoParcela);
      if (!Number.isInteger(parcelas) || parcelas < 2 || parcelas > 24) {
        this.erro.set('Informe de 2 a 24 parcelas, ou deixe os dois campos vazios.');
        return;
      }
      if (centavos === null || centavos <= 0) {
        this.erro.set('Informe o valor de cada parcela em reais, por exemplo 237,00.');
        return;
      }
      if (centavos > PARCELA_MAXIMA_CENTAVOS) {
        this.erro.set('A parcela pode ir até R$ 100.000,00.');
        return;
      }
      valor = { parcelas, parcela_centavos: centavos };
    }
    const mensagem = valor
      ? `Anual no cartão do plano ${p.nome}: ${valor.parcelas}x de ${reaisDeCentavos(valor.parcela_centavos)} (${reaisDeCentavos(valor.parcelas * valor.parcela_centavos)}). O cliente paga pela fatura da 1ª parcela, no cartão.`
      : `O plano ${p.nome} fica sem anual no cartão.`;
    this.pendente.set({ id: ++proximaPendencia, plano: p.codigo, titulo: `Anual no cartão de ${p.nome}`, mensagem, rotulo: 'Salvar o anual no cartão', perigo: false, agir: (m) => this.servico.anualNoCartao(p.codigo, valor, m).subscribe(this.feito('Anual no cartão salvo.')) });
  }

  protected mudarAdicional(codigo: string, valor: string): void {
    this.adicionais.update((a) => ({ ...a, [codigo]: valor }));
  }

  // Spec O, O7: só cadastra o preço do número adicional (motivo e quem ficam na auditoria); nada é cobrado por ele
  protected pedirAdicional(p: PlanoDaEquipe): void {
    this.erro.set('');
    this.ok.set('');
    const texto = this.adicional(p).trim();
    const centavos = texto === '' ? null : centavosDeReais(texto);
    if (texto !== '' && (centavos === null || centavos < 0)) {
      this.erro.set('Informe o preço em reais, por exemplo 97,00, ou deixe vazio.');
      return;
    }
    const mensagem = centavos === null ? `O plano ${p.nome} fica sem preço de número adicional.` : `Número adicional do plano ${p.nome}: ${reaisDeCentavos(centavos)} (só cadastro, sem cobrança automática).`;
    this.pendente.set({ id: ++proximaPendencia, plano: p.codigo, titulo: `Preço do número adicional de ${p.nome}`, mensagem, rotulo: 'Salvar o preço', perigo: false, agir: (m) => this.servico.precoDoNumeroAdicional(p.codigo, centavos, m).subscribe(this.feito('Preço do número adicional salvo.')) });
  }

  protected arrumarValor(codigo: string): void {
    const c = centavosDeReais(this.f(codigo).valor);
    if (c !== null) this.mudar(codigo, 'valor', reaisDeCentavos(c));
  }

  // R3: a confirmação diz o nome do plano e quantas assinaturas ele tem (a contagem vem da API; não canceladas).
  protected pedirLigar(p: PlanoDaEquipe): void {
    this.erro.set('');
    this.ok.set('');
    if (!p.ativo) {
      this.pendente.set({ id: ++proximaPendencia, plano: p.codigo, titulo: `Ligar o plano ${p.nome}`, mensagem: `O plano ${p.nome} volta a ser oferecido.`, rotulo: 'Ligar o plano', perigo: false, agir: (m) => this.servico.ligarPlano(p.codigo, true, m).subscribe(this.feito('Plano atualizado.')) });
      return;
    }
    this.servico.assinaturasDoPlano(p.codigo).subscribe({
      next: (assinaturas) => {
        const n = assinaturas.length;
        const quantas = n === 0 ? 'Ele não tem assinaturas.' : n === 1 ? 'Ele tem 1 assinatura.' : `Ele tem ${n} assinaturas.`;
        this.pendente.set({ id: ++proximaPendencia, plano: p.codigo, titulo: `Desligar o plano ${p.nome}?`, mensagem: quantas, rotulo: 'Desligar o plano', perigo: true, agir: (m) => this.servico.ligarPlano(p.codigo, false, m).subscribe(this.feito('Plano atualizado.')) });
      },
      error: (e: unknown) => this.erro.set(mensagemErro(e, 'Não foi possível contar as assinaturas do plano.')),
    });
  }

  // R1: o valor digitado em reais vira centavos inteiros; a confirmação repete o preço, para quem e desde quando.
  protected pedirPreco(p: PlanoDaEquipe): void {
    this.erro.set('');
    this.ok.set('');
    const form = this.f(p.codigo);
    const centavos = centavosDeReais(form.valor);
    if (centavos === null || centavos <= 0) {
      this.erro.set('Informe o preço em reais, por exemplo 297,00.');
      return;
    }
    const dias = Number(form.dias);
    if (form.aplicacao === 'todas_em_dias' && (!Number.isInteger(dias) || dias < 1 || dias > 365)) {
      this.erro.set('Informe os dias de aviso (1 a 365).');
      return;
    }
    const corpo: Record<string, unknown> = { periodicidade: form.periodicidade, valor_centavos: centavos, aplicacao: form.aplicacao };
    if (form.desde) corpo['vigente_desde'] = form.desde;
    if (form.aplicacao === 'todas_em_dias') corpo['dias_para_existentes'] = dias;
    const inicio = form.desde ? form.desde : hojeIso();
    const periodo = form.periodicidade === 'anual' ? 'anual' : 'mensal';
    const preco = reaisDeCentavos(centavos);
    const mensagem =
      form.aplicacao === 'novas'
        ? `Novo preço ${periodo}: ${preco}, para assinaturas novas, a partir de ${diaMes(inicio)}.`
        : form.aplicacao === 'todas_em_dias'
          ? `Novo preço ${periodo}: ${preco}, para assinaturas novas a partir de ${diaMes(inicio)} e para as existentes a partir de ${diaMes(somarDias(inicio, dias))} (com aviso).`
          : `Novo preço ${periodo}: ${preco}, para assinaturas novas a partir de ${diaMes(inicio)} e para as existentes já no próximo vencimento.`;
    this.pendente.set({ id: ++proximaPendencia, plano: p.codigo, titulo: `Novo preço de ${p.nome}`, mensagem, rotulo: 'Criar a versão', perigo: false, agir: (m) => this.servico.novoPreco(p.codigo, { ...corpo, motivo: m }).subscribe(this.feito('Versão de preço criada.')) });
  }

  protected confirmar(motivo: string): void {
    const c = this.pendente();
    this.pendente.set(null);
    c?.agir(motivo);
  }
}

let proximaPendencia = 0;

interface FormularioDePreco {
  periodicidade: string;
  valor: string;
  desde: string;
  aplicacao: string;
  dias: string;
}

interface Pendencia {
  id: number;
  plano: string;
  titulo: string;
  mensagem: string;
  rotulo: string;
  perigo: boolean;
  agir: (motivo: string) => void;
}

function hojeIso(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function somarDias(iso: string, dias: number): string {
  const [a, m, d] = iso.split('-').map(Number);
  const x = new Date(a, m - 1, d + dias);
  return `${x.getFullYear()}-${String(x.getMonth() + 1).padStart(2, '0')}-${String(x.getDate()).padStart(2, '0')}`;
}

function diaMes(iso: string): string {
  const m = /^\d{4}-(\d{2})-(\d{2})$/.exec(iso);
  return m ? `${m[2]}/${m[1]}` : iso;
}
