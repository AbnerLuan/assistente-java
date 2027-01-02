import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AtendimentoService } from '../atendimento/atendimento.service';
import { Bloqueio } from '../core/api';
import { EuService } from '../core/eu.service';
import { NumerosService } from '../numeros/numeros.service';
import { Avisos } from '../shared/avisos';
import { Confirmacao } from '../shared/confirmacao';
import { mensagemErro } from '../shared/erro';
import { contatoLegivel, telefoneLegivel } from '../shared/telefone';
import { erroDoNumero, mascararDigitado } from './mascara-do-telefone';

const JID_CONTATO = /^\d{8,20}(@s\.whatsapp\.net)?$/;

export const TEXTO_PEDIU_PARA_NAO_SER_ATENDIDO =
  'Quem pediu para não ser atendido. A conversa fica silenciada e a IA nunca responde a este contato neste número.';

// Spec O, O3: o segundo tipo da lista "IA não responde". "Pediu para não ser atendido" é o bloqueio do contato (bloqueio_contato): silencia a conversa e é a lista de supressão que a
// exclusão por titular mantém de propósito. O cliente só vê; bloquear e desbloquear são da equipe (`equipe`), com confirmação.
@Component({
  selector: 'app-bloqueados-do-numero',
  imports: [DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./cliente.css', '../numeros/numero/aba.css'],
  template: `
    @if (podeVer()) {
      <section class="otz-card" aria-labelledby="titulo-bloqueios" data-bloqueados>
        <div class="otz-secao__cabecalho">
          <h3 class="otz-secao__titulo" id="titulo-bloqueios">Pediu para não ser atendido</h3>
          <div class="otz-secao__contadores">
            <span class="otz-tag otz-tag--neutra" data-contagem>
              {{ bloqueios().length === 1 ? '1 contato' : bloqueios().length + ' contatos' }}
            </span>
          </div>
        </div>
        <div class="aba__secao">
          <p class="aba__nota" data-bloqueados-texto>{{ texto }}</p>
          @if (erroBloqueios(); as e) {
            <p class="otz-campo__erro" role="alert">
              <i class="pi pi-exclamation-circle" aria-hidden="true"></i>{{ e }}
            </p>
            <div>
              <button class="otz-botao otz-botao--secundario" type="button" data-tentar-bloqueios (click)="carregarBloqueios(numeroId())">
                Tentar de novo
              </button>
            </div>
          }
          @if (podeBloquear()) {
            <form class="otz-filtros" aria-label="Bloquear contato" (submit)="bloquear($event)">
              <div class="otz-campo" [class.otz-campo--invalido]="jidInvalido()">
                <label class="otz-campo__rotulo" for="bloqueio-jid">Número com DDD</label>
                <input
                  class="otz-campo__controle"
                  id="bloqueio-jid"
                  type="tel"
                  inputmode="tel"
                  autocomplete="off"
                  data-fora-do-salvar
                  placeholder="(11) 99999-8888"
                  [value]="novoJid()"
                  (input)="digitarNumero($event)"
                  (blur)="tocado.set(true)"
                  [attr.aria-invalid]="jidInvalido() ? 'true' : null"
                  [attr.aria-describedby]="jidInvalido() ? 'bloqueio-jid-erro' : 'bloqueio-jid-ajuda'"
                />
                <p class="otz-kpi__referencia" id="bloqueio-jid-ajuda">
                  Brasil por padrão. Para outro país, comece com + e o código do país.
                </p>
                @if (jidInvalido()) {
                  <p id="bloqueio-jid-erro" class="otz-campo__erro" role="alert">
                    <i class="pi pi-exclamation-circle" aria-hidden="true"></i>{{ erroDoNumeroDigitado() }}
                  </p>
                }
              </div>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="bloqueio-motivo">Motivo (opcional)</label>
                <input
                  class="otz-campo__controle"
                  id="bloqueio-motivo"
                  maxlength="200"
                  [value]="novoMotivo()"
                  (input)="novoMotivo.set($any($event.target).value)"
                />
              </div>
              <div class="otz-campo aba__enviar">
                <button class="otz-botao otz-botao--secundario" type="submit" [disabled]="ocupado() || !novoJid().trim() || erroDoNumeroDigitado() !== null">
                  <i class="pi pi-ban" aria-hidden="true"></i>Bloquear
                </button>
              </div>
            </form>
          }
          @if (!bloqueios().length) {
            <div class="otz-estado" data-bloqueados-vazio>
              <i class="pi pi-ban otz-estado__icone" aria-hidden="true"></i>
              <p class="otz-estado__titulo">Nenhum contato bloqueado</p>
              <p class="otz-estado__texto">
                Quando alguém pedir, o contato aparece aqui e a IA nunca mais responde a ele neste número.
              </p>
            </div>
          } @else {
            <div
              class="otz-tabela-rolagem"
              [attr.tabindex]="equipe() ? null : 0"
              [attr.role]="equipe() ? null : 'region'"
              [attr.aria-label]="equipe() ? null : 'Tabela de quem pediu para não ser atendido'"
            >
              <table role="table" [attr.data-lista-no-celular]="!equipe() ? '' : null" class="otz-tabela otz-tabela--compacta" aria-labelledby="titulo-bloqueios">
                <thead role="rowgroup">
                  <tr role="row">
                    <th role="columnheader" scope="col">Contato</th>
                    <th role="columnheader" scope="col">Motivo</th>
                    <th role="columnheader" scope="col" class="otz-num">Desde</th>
                    <th role="columnheader" scope="col"><span class="otz-sr-only">Ações</span></th>
                  </tr>
                </thead>
                <tbody role="rowgroup">
                  @for (b of bloqueios(); track b.jid) {
                    <tr role="row" data-bloqueado>
                      <td role="cell" class="aba__jid"><span [title]="b.jid">{{ contato(b.jid) }}</span></td>
                      <td role="cell" data-rotulo="Motivo" class="aba__motivo">
                        @if (b.motivo) {
                          {{ b.motivo }}
                        } @else {
                          <em>Sem motivo</em>
                        }
                      </td>
                      <td role="cell" data-rotulo="Desde" class="otz-num aba__data">{{ b.criado_em | date: 'dd/MM/yyyy' }}</td>
                      <td role="cell" class="aba__acoes">
                        @if (podeBloquear()) {
                          <button
                            class="otz-botao otz-botao--secundario"
                            type="button"
                            [attr.aria-label]="'Desbloquear ' + contato(b.jid)"
                            [disabled]="ocupado()"
                            (click)="desbloquear(b)"
                          >
                            <i class="pi pi-lock-open" aria-hidden="true"></i>Desbloquear
                          </button>
                        }
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          }
        </div>
      </section>
    }
  `,
})
export class BloqueadosDoNumero {
  // O número conectado de que é a lista
  readonly numeroId = input.required<number>();
  // A equipe bloqueia e desbloqueia nesta tela; o cliente só vê. A restrição é só visual: o servidor não a impõe (quem tem atendimento_bloqueios editar ainda bloqueia e desbloqueia
  // pela tela da conversa), até o dono decidir se tira essas ações do cliente (docs/pendencias.md, Spec O3)
  readonly equipe = input(false);
  // A página do número recarrega as conversas silenciadas depois de mexer no bloqueio
  readonly mudou = output<void>();

  private readonly servico = inject(AtendimentoService);
  private readonly eu = inject(EuService);
  private readonly numeros = inject(NumerosService);
  private readonly avisos = inject(Avisos);
  private readonly confirmacao = inject(Confirmacao);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly bloqueios = signal<Bloqueio[]>([]);
  protected readonly erroBloqueios = signal<string | null>(null);
  protected readonly novoJid = signal('');
  protected readonly novoMotivo = signal('');
  protected readonly ocupado = signal(false);

  protected readonly texto = TEXTO_PEDIU_PARA_NAO_SER_ATENDIDO;
  protected readonly contato = contatoLegivel;
  // U5, lote 7 (U20c): o mesmo campo de número dos "Números ignorados": máscara "(11) 99999-8888", Brasil por padrão, "+" e o código do país para outro país.
  // O jid completo ("...@s.whatsapp.net", colado da conversa) continua valendo como está.
  protected readonly tocado = signal(false);
  protected readonly erroDoNumeroDigitado = computed(() => {
    const t = this.novoJid().trim();
    if (!t) return null;
    if (t.includes('@')) return JID_CONTATO.test(t) ? null : 'Use o número com DDD ou o jid terminado em @s.whatsapp.net.';
    return erroDoNumero(t);
  });
  protected readonly jidInvalido = computed(() => {
    const t = this.novoJid().trim();
    // O erro de um número ainda incompleto só aparece quando a pessoa sai do campo; o jid malformado, na hora
    const demais = t.replace(/\D/g, '').length > 11 && !t.startsWith('+');
    return !!t && this.erroDoNumeroDigitado() !== null && (t.includes('@') || demais || this.tocado());
  });
  // O que vai ao servidor: o jid como veio, ou os dígitos com o código do país (55 no Brasil)
  private jidParaEnviar(): string {
    const t = this.novoJid().trim();
    if (t.includes('@')) return t;
    const digitos = t.replace(/\D/g, '');
    return t.startsWith('+') ? digitos : `55${digitos}`;
  }
  protected readonly podeVer = computed(() => this.eu.pode('atendimento_bloqueios'));
  protected readonly podeBloquear = computed(() => this.equipe() && this.eu.podeEditar('atendimento_bloqueios'));

  // Cada troca de número abre uma nova visita: a resposta de uma ação do número anterior não mexe na tela nova.
  private visita = 0;
  // Tela destruída: a resposta que chegar só avisa, dizendo de qual número era
  private destruido = false;

  constructor() {
    this.destroyRef.onDestroy(() => (this.destruido = true));
    effect(() => {
      const id = this.numeroId();
      // A lista depende da permissão; lida aqui para a carga acompanhar o /api/eu
      this.podeVer();
      untracked(() => {
        this.visita++;
        this.ocupado.set(false);
        this.novoJid.set('');
        this.tocado.set(false);
        this.novoMotivo.set('');
        this.bloqueios.set([]);
        if (Number.isSafeInteger(id)) this.carregarBloqueios(id);
      });
    });
  }

  private mostrando(id: number): boolean {
    return !this.destruido && Object.is(id, this.numeroId());
  }

  private apelidoDe(id: number): string {
    return this.numeros.lista().find((n) => n.id === id)?.apelido ?? `Número ${id}`;
  }

  // Resposta que chega depois de trocar de número só avisa, dizendo de qual era.
  private noNumero(id: number, mensagem: string): string {
    return this.mostrando(id) ? mensagem : `${this.apelidoDe(id)}: ${mensagem}`;
  }

  private outroNumero(id: number): string | undefined {
    return this.mostrando(id) ? undefined : this.apelidoDe(id);
  }

  protected digitarNumero(evento: Event): void {
    const campo = evento.target as HTMLInputElement;
    const texto = campo.value;
    // O jid colado fica como veio; no telefone, ver mascararDigitado (o 55 só cai no número inteiro colado)
    const colado = (evento as InputEvent).inputType === 'insertFromPaste';
    const mascarado = texto.includes('@') ? texto : mascararDigitado(texto, this.novoJid(), colado);
    campo.value = mascarado;
    this.novoJid.set(mascarado);
  }

  protected carregarBloqueios(id: number): void {
    if (!this.podeVer()) return;
    this.erroBloqueios.set(null);
    this.servico.bloqueios(id).subscribe({
      next: (lista) => {
        if (this.mostrando(id)) this.bloqueios.set(lista);
      },
      error: (e: unknown) => {
        if (this.mostrando(id)) {
          this.erroBloqueios.set(mensagemErro(e, 'Não foi possível carregar os contatos que pediram para não ser atendidos.'));
        }
      },
    });
  }

  protected bloquear(evento: Event): void {
    evento.preventDefault();
    this.tocado.set(true);
    if (this.ocupado() || !this.novoJid().trim() || this.erroDoNumeroDigitado() !== null || !this.podeBloquear()) return;
    const jid = this.jidParaEnviar();
    const id = this.numeroId();
    const visita = this.visita;
    const motivo = this.novoMotivo().trim() || null;
    // Spec 32: o mesmo diálogo do bloqueio pela conversa; "Cancelar" mantém o texto do campo.
    this.confirmacao
      .perguntar({
        titulo: 'Bloquear contato',
        mensagem:
          `${telefoneLegivel(contatoLegivel(jid))} fica silenciado em ${this.apelidoDe(id)}: a IA nunca vai atender ` +
          'este contato neste número. As mensagens continuam registradas.',
        confirmar: 'Bloquear',
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (!sim || visita !== this.visita || this.ocupado()) return;
        this.ocupado.set(true);
        this.servico.bloquear(id, jid, motivo).subscribe({
          next: () => {
            this.avisos.sucesso(this.noNumero(id, 'Contato bloqueado.'));
            if (visita === this.visita) {
              this.ocupado.set(false);
              this.novoJid.set('');
              this.tocado.set(false);
              this.novoMotivo.set('');
            }
            if (this.mostrando(id)) {
              this.carregarBloqueios(id);
              this.mudou.emit();
            }
          },
          error: (e: unknown) => {
            if (visita === this.visita) this.ocupado.set(false);
            this.avisos.erro(e, 'Não foi possível bloquear o contato.', this.outroNumero(id));
          },
        });
      });
  }

  protected desbloquear(b: Bloqueio): void {
    if (this.ocupado()) return;
    const id = b.numero_id;
    const visita = this.visita;
    this.confirmacao
      .perguntar({
        titulo: 'Desbloquear contato',
        mensagem:
          `${contatoLegivel(b.jid)} volta a ser atendido neste número. ` +
          'A conversa fica com a equipe até alguém passar para a IA.',
        confirmar: 'Desbloquear',
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (!sim || visita !== this.visita || this.ocupado()) return;
        this.ocupado.set(true);
        this.servico.desbloquear(id, b.jid).subscribe({
          next: () => {
            if (visita === this.visita) this.ocupado.set(false);
            this.avisos.sucesso(this.noNumero(id, 'Contato desbloqueado: a conversa fica com a equipe.'));
            if (this.mostrando(id)) {
              this.carregarBloqueios(id);
              this.mudou.emit();
            }
          },
          error: (e: unknown) => {
            if (visita === this.visita) this.ocupado.set(false);
            this.avisos.erro(e, 'Não foi possível desbloquear o contato.', this.outroNumero(id));
          },
        });
      });
  }
}
