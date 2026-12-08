import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { RouterLink } from '@angular/router';
import { rotuloDoNicho } from '../shared/formatos-da-equipe';
import { EtapaDaAtivacao, EstadoDaEtapa, ProximoPassoDaEquipe as CodigoDoPasso } from '../core/api';
import { LEITURA_DO_ESTADO, apoioDaEtapa, ativacaoConcluida, tituloDaEtapa } from '../cliente/etapas-da-ativacao';
import { mensagemErro } from '../shared/erro';
import { AtivacaoDaEquipeService } from './ativacao-da-equipe.service';
import { VerComoService } from './ver-como.service';

// Spec K1, G4: depois de aprovar, o que a equipe ainda faz por conta própria. O botão abre o "Ver como" do cliente já na tela Configurar a IA (é lá que se aplicam as instruções);
// o aviso some quando o servidor deixa de mandar o passo (o modelo do nicho foi aplicado a um número do cliente).
// Spec X, lote 2 (DXL2.3): o cartão mostra também as seis etapas da ativação que o cliente acompanha no Início; a equipe marca as duas manuais (serviços conferidos e conversa de ativação).
@Component({
  selector: 'app-proximo-passo-da-equipe',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    .etapas { list-style: none; margin: 0; padding: 0; }
    .etapas__item { display: flex; flex-wrap: wrap; align-items: flex-start; gap: var(--otz-space-xs); padding-block: var(--otz-space-2xs); }
    .etapas__texto { display: flex; flex-direction: column; flex: 1 1 14rem; gap: var(--otz-space-3xs, 0.25rem); }
    .etapas__titulo { font-weight: 600; }
    .etapas__acoes { display: flex; flex-wrap: wrap; align-items: center; gap: var(--otz-space-xs); }
  `,
  template: `
    <section class="otz-card" aria-labelledby="proximo-passo" data-proximo-passo>
      <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="proximo-passo">Próximo passo da equipe</h2></div>
      @if (passo(); as codigo) {
        <p data-passo-titulo>{{ titulo(codigo) }}</p>
        <p class="otz-campo__ajuda" data-passo-ajuda>{{ ajuda(codigo) }}</p>
      }
      @if (etapas().length) {
        <ul class="etapas" data-etapas-da-ativacao>
          @for (e of etapas(); track e.etapa) {
            <li class="etapas__item" [attr.data-etapa]="e.etapa" [attr.data-estado]="e.estado">
              <i
                class="pi"
                [class.pi-check-circle]="e.estado === 'feito'"
                [class.pi-clock]="e.estado === 'andamento'"
                [class.pi-circle]="e.estado === 'falta'"
                aria-hidden="true"
              ></i>
              <span class="etapas__texto">
                <span class="etapas__titulo">{{ tituloDaEtapa(e) }}</span>
                @if (apoioDaEtapa(e); as apoio) {
                  <span class="otz-kpi__referencia" data-apoio-da-etapa>{{ apoio }}</span>
                }
              </span>
              <span class="otz-sr-only">{{ leitura(e.estado) }}</span>
              @if (e.etapa === 'servicos_conferidos') {
                <span class="etapas__acoes">
                  @if (e.estado !== 'andamento' && e.estado !== 'feito') {
                    <button type="button" class="otz-botao otz-botao--secundario" data-marcar="servicos-andamento" [disabled]="salvando()" (click)="marcar('servicos_conferidos', 'andamento')">Em andamento</button>
                  }
                  @if (e.estado !== 'feito') {
                    <button type="button" class="otz-botao" data-marcar="servicos-feito" [disabled]="salvando()" (click)="marcar('servicos_conferidos', 'feito')">Marcar como feito</button>
                  } @else {
                    <button type="button" class="otz-botao otz-botao--secundario" data-marcar="servicos-falta" [disabled]="salvando()" (click)="marcar('servicos_conferidos', 'falta')">Desfazer</button>
                  }
                </span>
              }
              @if (e.etapa === 'conversa_de_ativacao') {
                <span class="etapas__acoes">
                  <label class="otz-sr-only" for="data-da-conversa">Data e hora da conversa</label>
                  <input id="data-da-conversa" class="otz-campo__controle" type="datetime-local" data-data-da-conversa [value]="dataDigitada()" (input)="dataDigitada.set($any($event.target).value)" />
                  <button type="button" class="otz-botao otz-botao--secundario" data-marcar="conversa-marcada" [disabled]="salvando() || !dataDigitada()" (click)="marcarConversa('andamento')">Marcar data</button>
                  @if (e.estado !== 'feito') {
                    <button type="button" class="otz-botao" data-marcar="conversa-feita" [disabled]="salvando()" (click)="marcarConversa('feito')">Marcar como feita</button>
                  } @else {
                    <button type="button" class="otz-botao otz-botao--secundario" data-marcar="conversa-falta" [disabled]="salvando()" (click)="marcarConversa('falta')">Desfazer</button>
                  }
                </span>
              }
            </li>
          }
        </ul>
      }
      @if (erroDaMarcacao(); as erro) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-marcacao>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro }}</span>
        </div>
      }
      @if (verComo.erro(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-passo>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      }
      <div class="otz-secao__acoes">
        <button type="button" class="otz-botao" data-abrir-configuracao [disabled]="verComo.abrindo() !== null" (click)="verComo.abrir(clienteId(), 'configurar')">
          Abrir a configuração da IA
        </button>
        @if (comLinkDasRespostas()) {
          <a class="otz-botao otz-botao--secundario" data-ver-respostas [routerLink]="['/equipe/cadastros', clienteId()]">Respostas do cadastro</a>
        }
      </div>
    </section>
  `,
})
export class ProximoPassoDaEquipe {
  protected readonly verComo = inject(VerComoService);
  private readonly servico = inject(AtivacaoDaEquipeService);
  readonly clienteId = input.required<number>();
  readonly nicho = input<string | null>(null);
  readonly comLinkDasRespostas = input(false);
  // U13: o código que o servidor manda; sem ele vale o primeiro passo. Nulo: só as etapas da ativação (o modelo já foi aplicado)
  readonly passo = input<CodigoDoPasso | null>('aplicar_modelo');
  // Spec X, lote 2: as seis etapas que o servidor manda na ficha
  readonly ativacao = input<EtapaDaAtivacao[] | null | undefined>(null);

  // O que a rota respondeu na última marcação vale até a ficha ser lida de novo
  private readonly marcadas = signal<EtapaDaAtivacao[] | null>(null);
  protected readonly etapas = computed(() => this.marcadas() ?? this.ativacao() ?? []);
  protected readonly salvando = signal(false);
  protected readonly erroDaMarcacao = signal<string | null>(null);
  protected readonly dataDigitada = signal('');

  protected readonly tituloDaEtapa = tituloDaEtapa;
  protected readonly apoioDaEtapa = (e: EtapaDaAtivacao): string | null => {
    // A dica antiga (aplicar o modelo, preencher os serviços) vira o apoio da etapa dos serviços, quando ela ainda é da equipe
    if (e.etapa === 'servicos_conferidos' && e.estado !== 'feito' && this.passo()) return this.ajuda(this.passo()!);
    return apoioDaEtapa(e);
  };

  constructor() {
    // A data combinada vem da ficha para o campo (hora de Brasília, no formato do datetime-local)
    effect(() => {
      const conversa = this.etapas().find((e) => e.etapa === 'conversa_de_ativacao');
      untracked(() => this.dataDigitada.set(paraCampo(conversa?.marcada_para)));
    });
  }

  protected leitura(estado: EstadoDaEtapa): string {
    return LEITURA_DO_ESTADO[estado];
  }

  protected marcar(etapa: 'servicos_conferidos', estado: EstadoDaEtapa): void {
    this.enviar(etapa, estado, null);
  }

  protected marcarConversa(estado: EstadoDaEtapa): void {
    // "Marcar como feita" guarda a data digitada, se houver; "Desfazer" zera
    const data = estado === 'falta' ? null : deCampo(this.dataDigitada());
    this.enviar('conversa_de_ativacao', estado, data);
  }

  private enviar(etapa: 'servicos_conferidos' | 'conversa_de_ativacao', estado: EstadoDaEtapa, data: string | null): void {
    this.salvando.set(true);
    this.erroDaMarcacao.set(null);
    this.servico.marcar(this.clienteId(), etapa, estado, data).subscribe({
      next: (lista) => {
        this.marcadas.set(lista);
        this.salvando.set(false);
      },
      error: (e: unknown) => {
        this.erroDaMarcacao.set(mensagemErro(e, 'Não foi possível salvar a etapa.'));
        this.salvando.set(false);
      },
    });
  }

  protected titulo(codigo: CodigoDoPasso): string {
    if (codigo === 'preencher_servicos') return 'Preencher "Serviços e preços"';
    return `Aplicar o modelo de ${rotuloDoNicho(this.nicho() ?? 'estetica').toLowerCase()} e colar os serviços`;
  }

  protected ajuda(codigo: CodigoDoPasso): string {
    if (codigo === 'preencher_servicos') {
      return 'O modelo do nicho já está no número do cliente, mas a base ainda não tem "Serviços e preços": sem isso a IA não responde. Abra a configuração da IA do cliente e escreva os serviços e preços que ele mandou no cadastro.';
    }
    return 'O cliente já foi aprovado, mas a IA dele ainda não tem o modelo do nicho. Abra a configuração da IA do cliente e deixe as instruções com o modelo e os serviços e preços que ele mandou no cadastro.';
  }
}

// O cartão aparece quando há passo ou enquanto a ativação não terminou
export function cartaoDoProximoPasso(passo: CodigoDoPasso | null | undefined, ativacao: EtapaDaAtivacao[] | null | undefined): boolean {
  return !!passo || (!!ativacao && !ativacaoConcluida(ativacao));
}

const FUSO = 'America/Sao_Paulo';

// ISO com fuso -> "AAAA-MM-DDTHH:mm" na hora de Brasília, para o campo datetime-local
function paraCampo(iso: string | null | undefined): string {
  if (!iso) return '';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '';
  const partes = new Intl.DateTimeFormat('en-CA', { timeZone: FUSO, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }).formatToParts(d);
  const p = (t: string) => partes.find((x) => x.type === t)?.value ?? '';
  return `${p('year')}-${p('month')}-${p('day')}T${p('hour')}:${p('minute')}`;
}

// "AAAA-MM-DDTHH:mm" digitado (hora de Brasília, sem horário de verão desde 2019) -> ISO com o fuso -03:00
function deCampo(texto: string): string | null {
  return /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(texto) ? `${texto}:00-03:00` : null;
}
