import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { mensagemErro } from '../shared/erro';
import { CobrancaDaEquipeService, PlanoDaEquipe, dia, reais } from './cobranca.service';

// Spec A, D15: "Planos e preços". As versões de preço com data, motivo e autor; o preço novo com a escolha do que acontece com as assinaturas existentes; ligar e desligar o plano.
// Nenhum preço mora no painel: tudo vem da API (o preço é do banco).
@Component({
  selector: 'app-planos-page',
  imports: [],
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
    <div class="otz-campo">
      <label class="otz-campo__rotulo" for="planos-motivo">Motivo (3 a 500 caracteres)</label>
      <input class="otz-campo__controle" id="planos-motivo" maxlength="500" autocomplete="off" [value]="motivo()" (input)="motivo.set(valorDe($event))" />
    </div>
    @for (p of planos(); track p.codigo) {
      <section class="otz-card" [attr.data-plano]="p.codigo">
        <h2 class="otz-secao__titulo">{{ p.nome }} ({{ p.codigo }}) · {{ p.ativo ? 'ativo' : 'inativo' }}</h2>
        <p data-vigentes>Vigente: mensal {{ reais(p.vigentes.mensal) }} · anual {{ reais(p.vigentes.anual) }}</p>
        <div class="planos__linha">
          <button class="otz-botao otz-botao--secundario" type="button" data-ligar (click)="ligar(p)">{{ p.ativo ? 'Desligar o plano' : 'Ligar o plano' }}</button>
        </div>
        <ul>
          @for (v of p.precos; track v.id) {
            <li>
              {{ v.periodicidade }} · {{ reais(v.valor_centavos) }} · desde {{ dia(v.vigente_desde) }} · {{ v.aplicacao }}@if (v.dias_para_existentes) { ({{ v.dias_para_existentes }} dias) }
              · {{ v.motivo }}@if (v.criado_por) { · {{ v.criado_por }} }
            </li>
          }
        </ul>
        <h3 class="otz-secao__titulo">Preço novo</h3>
        <div class="planos__linha">
          <select class="otz-campo__controle" aria-label="Periodicidade" (change)="periodicidade.set(valorDe($event))">
            <option value="mensal" selected>Mensal</option>
            <option value="anual">Anual</option>
          </select>
          <input class="otz-campo__controle" aria-label="Valor em centavos" inputmode="numeric" placeholder="Valor em centavos" [value]="valor()" (input)="valor.set(valorDe($event))" />
          <input class="otz-campo__controle" aria-label="Vale a partir de" type="date" [value]="desde()" (input)="desde.set(valorDe($event))" />
          <select class="otz-campo__controle" aria-label="Assinaturas existentes" (change)="aplicacao.set(valorDe($event))">
            <option value="novas" selected>Só as assinaturas novas</option>
            <option value="todas_em_dias">Todas, daqui a X dias (com aviso)</option>
            <option value="todas_agora">Todas, já no próximo vencimento</option>
          </select>
          @if (aplicacao() === 'todas_em_dias') {
            <input class="otz-campo__controle" aria-label="Dias de aviso" inputmode="numeric" placeholder="Dias (1 a 365)" [value]="dias()" (input)="dias.set(valorDe($event))" />
          }
          <button class="otz-botao" type="button" data-novo-preco (click)="novoPreco(p)">Criar a versão</button>
        </div>
      </section>
    }
  `,
})
export class PlanosPage {
  private readonly servico = inject(CobrancaDaEquipeService);
  protected readonly planos = signal<PlanoDaEquipe[]>([]);
  protected readonly erro = signal('');
  protected readonly ok = signal('');
  protected readonly motivo = signal('');
  protected readonly periodicidade = signal('mensal');
  protected readonly valor = signal('');
  protected readonly desde = signal('');
  protected readonly aplicacao = signal('novas');
  protected readonly dias = signal('');
  protected readonly dia = dia;
  protected readonly reais = reais;

  constructor() {
    this.carregar();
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

  private motivoOk(): boolean {
    const tamanho = this.motivo().trim().length;
    if (tamanho >= 3 && tamanho <= 500) return true;
    this.erro.set('Informe o motivo (3 a 500 caracteres).');
    return false;
  }

  protected ligar(p: PlanoDaEquipe): void {
    if (this.motivoOk()) this.servico.ligarPlano(p.codigo, !p.ativo, this.motivo().trim()).subscribe(this.feito('Plano atualizado.'));
  }

  protected novoPreco(p: PlanoDaEquipe): void {
    const valor = Number(this.valor());
    if (!Number.isInteger(valor) || valor <= 0) {
      this.erro.set('Informe o valor em centavos.');
      return;
    }
    if (!this.motivoOk()) return;
    const corpo: Record<string, unknown> = { periodicidade: this.periodicidade(), valor_centavos: valor, aplicacao: this.aplicacao(), motivo: this.motivo().trim() };
    if (this.desde()) corpo['vigente_desde'] = this.desde();
    if (this.aplicacao() === 'todas_em_dias') corpo['dias_para_existentes'] = Number(this.dias());
    this.servico.novoPreco(p.codigo, corpo).subscribe(this.feito('Versão de preço criada.'));
  }
}
