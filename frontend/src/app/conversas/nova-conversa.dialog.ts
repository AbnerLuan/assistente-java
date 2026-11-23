import {
  ChangeDetectionStrategy,
  ChangeDetectorRef,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AbstractControl, FormBuilder, ValidationErrors, Validators } from '@angular/forms';
import { Conversa } from '../core/api';
import { AgentesService } from '../agentes/agentes.service';
import { ServicosService } from '../servicos/servicos.service';
import { JanelaRef } from '../atendimento/dialogo/janela-modal';
import { ConversasService } from './conversas.service';
import { DestinosPorTipo, carregarDestinos, rotuloTipoDestino } from './destinos';
import { Avisos } from '../shared/avisos';
import { mensagemErro } from '../shared/erro';

// Número puro (com DDI) ou jid completo: 5511999999999, 5511999999999@s.whatsapp.net, 1203...@g.us
const PADRAO_JID = /^(\d{8,20}|[\w.:-]+@[\w.-]+)$/;

function semEnfeites(bruto: string): string {
  return bruto.trim().replace(/^\+/, '');
}

export function normalizarJid(bruto: string): string {
  const jid = semEnfeites(bruto);
  return /^\d+$/.test(jid) ? `${jid}@s.whatsapp.net` : jid;
}

// Valida o que vai ser enviado (sem espaços nas pontas nem "+" inicial), não o texto digitado.
function jidValido(controle: AbstractControl<string>): ValidationErrors | null {
  const bruto = controle.value ?? '';
  if (!bruto) return null;
  return PADRAO_JID.test(semEnfeites(bruto)) ? null : { jid: true };
}

type CampoTexto = 'jid' | 'apelido' | 'destino_tipo' | 'destino_id';

// Spec 24b: aberto pela JanelaModal; fecha com a conversa criada (ou sem nada, se cancelou). Sem
// ReactiveFormsModule: o formControlName poria classes ng-* fora do design system; o FormGroup continua
// como modelo e o template liga cada campo à mão.
// TODO(design-system): caixa de seleção (docs/pendencias.md, seção 10).
@Component({
  selector: 'app-nova-conversa-dialog',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './nova-conversa.dialog.css',
  template: `
    <form class="nova-conversa" novalidate (submit)="$event.preventDefault(); salvar()">
      <div class="nova-conversa__cabecalho">
        <h2 class="nova-conversa__titulo" id="nova-conversa-titulo">Nova conversa</h2>
        <p class="nova-conversa__descricao" id="nova-conversa-descricao">
          O assistente passa a responder a este número (ou grupo) com o destino escolhido.
        </p>
      </div>

      <div class="otz-campo" [class.otz-campo--invalido]="mostrarErro('jid')">
        <label class="otz-campo__rotulo" for="nova-jid">Jid</label>
        <input
          class="otz-campo__controle"
          id="nova-jid"
          autocomplete="off"
          required
          placeholder="5511999999999@s.whatsapp.net"
          [value]="form.controls.jid.value"
          [attr.aria-invalid]="mostrarErro('jid') ? true : null"
          [attr.aria-describedby]="mostrarErro('jid') ? 'nova-jid-erro nova-jid-dica' : 'nova-jid-dica'"
          (input)="mudar('jid', $event)"
          (blur)="form.controls.jid.markAsTouched()"
        />
        @if (mostrarErro('jid')) {
          <p class="otz-campo__erro" id="nova-jid-erro">
            <i class="pi pi-exclamation-circle" aria-hidden="true"></i>
            @if (form.controls.jid.hasError('required')) {
              <span>Informe o jid.</span>
            } @else {
              <span>Jid inválido. Use o número com DDI (só dígitos) ou o jid completo.</span>
            }
          </p>
        }
        <p class="nova-conversa__apoio" id="nova-jid-dica">
          Número com DDI completa com <code>&#64;s.whatsapp.net</code>; grupos terminam em
          <code>&#64;g.us</code>.
        </p>
      </div>

      <div class="otz-campo">
        <label class="otz-campo__rotulo" for="nova-apelido">Apelido</label>
        <input
          class="otz-campo__controle"
          id="nova-apelido"
          maxlength="100"
          autocomplete="off"
          [value]="form.controls.apelido.value"
          (input)="mudar('apelido', $event)"
        />
      </div>

      @if (carregando()) {
        <p class="nova-conversa__carregando" aria-busy="true">
          <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Carregando destinos…
        </p>
      } @else if (erroDestinos()) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert">
          <i class="pi pi-times-circle" aria-hidden="true"></i
          ><span>{{ erroDestinos() }} Feche e abra de novo para tentar outra vez.</span>
        </div>
      } @else {
        <div class="nova-conversa__campos">
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="nova-tipo">Tipo de destino</label>
            <select class="otz-campo__controle" id="nova-tipo" (change)="escolherTipo($event)">
              @for (t of tipos(); track t) {
                <option [value]="t" [selected]="tipoEscolhido() === t">{{ rotulo(t) }}</option>
              }
            </select>
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="mostrarErro('destino_id')">
            <label class="otz-campo__rotulo" for="nova-destino">Destino</label>
            <select
              class="otz-campo__controle"
              id="nova-destino"
              [attr.aria-invalid]="mostrarErro('destino_id') ? true : null"
              [attr.aria-describedby]="
                !candidatos().length
                  ? 'nova-destino-dica'
                  : mostrarErro('destino_id')
                    ? 'nova-destino-erro'
                    : null
              "
              (change)="mudar('destino_id', $event)"
              (blur)="form.controls.destino_id.markAsTouched()"
            >
              <option value="" disabled [selected]="!form.controls.destino_id.value">
                {{ candidatos().length ? 'Escolha…' : 'Nada cadastrado deste tipo' }}
              </option>
              @for (d of candidatos(); track d.id) {
                <option
                  [value]="'' + d.id"
                  [disabled]="!d.ativo"
                  [selected]="form.controls.destino_id.value === '' + d.id"
                >
                  {{ d.nome }}{{ d.ativo ? '' : ' (inativo)' }}
                </option>
              }
            </select>
            @if (!candidatos().length) {
              <p class="nova-conversa__apoio" id="nova-destino-dica">
                Cadastre um {{ rotulo(tipoEscolhido()).toLowerCase() }} antes, ou troque o tipo.
              </p>
            } @else if (mostrarErro('destino_id')) {
              <p class="otz-campo__erro" id="nova-destino-erro">
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>Escolha o destino.</span>
              </p>
            }
          </div>
        </div>
      }

      <!-- TODO(design-system): caixa de seleção. Checkbox nativo até o design system ter o dele. -->
      <label class="nova-conversa__marcar">
        <input
          type="checkbox"
          id="nova-responder-sempre"
          [checked]="form.controls.responder_sempre.value"
          (change)="marcarResponderSempre($event)"
        />
        <span>Responder sempre (em grupo, responde mesmo sem ser mencionado)</span>
      </label>

      @if (erro()) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
        </div>
      }

      <div class="nova-conversa__acoes">
        <button class="otz-botao otz-botao--secundario" type="button" (click)="ref.fechar()">
          Cancelar
        </button>
        <button
          class="otz-botao"
          type="submit"
          [disabled]="enviando() || carregando() || form.invalid"
          [attr.aria-busy]="enviando() ? 'true' : null"
        >
          @if (enviando()) {
            <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Cadastrando…
          } @else {
            Cadastrar
          }
        </button>
      </div>
    </form>
  `,
})
export class NovaConversaDialog implements OnInit {
  protected readonly ref = inject<JanelaRef<Conversa>>(JanelaRef);
  private readonly conversas = inject(ConversasService);
  private readonly agentes = inject(AgentesService);
  private readonly servicos = inject(ServicosService);
  private readonly avisos = inject(Avisos);
  private readonly fb = inject(FormBuilder);
  private readonly cdr = inject(ChangeDetectorRef);
  private readonly destroyRef = inject(DestroyRef);

  // destino_id em texto: é o que o <select> nativo devolve; vira número só no envio.
  protected readonly form = this.fb.nonNullable.group({
    jid: ['', [Validators.required, jidValido]],
    apelido: [''],
    destino_tipo: ['', Validators.required],
    destino_id: ['', Validators.required],
    responder_sempre: [false],
  });

  protected readonly destinos = signal<DestinosPorTipo>({});
  protected readonly tipos = signal<string[]>([]);
  protected readonly carregando = signal(true);
  protected readonly erroDestinos = signal<string | null>(null);
  protected readonly enviando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly tipoEscolhido = signal('');
  // hasOwn: o tipo vem do servidor e não pode casar com constructor, toString etc. do protótipo.
  protected readonly candidatos = computed(() => {
    const d = this.destinos();
    const tipo = this.tipoEscolhido();
    return Object.hasOwn(d, tipo) ? d[tipo] : [];
  });

  protected readonly rotulo = rotuloTipoDestino;

  constructor() {
    // OnPush: sem as diretivas de formulário, quem avisa a view das mudanças do modelo é o FormGroup.
    this.form.events.pipe(takeUntilDestroyed()).subscribe(() => this.cdr.markForCheck());
  }

  ngOnInit(): void {
    this.agentes
      .opcoes()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (o) => {
          this.tipos.set(o.tipos_destino);
          carregarDestinos(this.agentes, this.servicos)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
              next: (d) => {
                this.destinos.set(d);
                this.carregando.set(false);
                if (o.tipos_destino.length) this.definirTipo(o.tipos_destino[0]);
              },
              error: (e: unknown) => this.falhaDestinos(e),
            });
        },
        error: (e: unknown) => this.falhaDestinos(e),
      });
  }

  protected mostrarErro(campo: 'jid' | 'destino_id'): boolean {
    const controle = this.form.controls[campo];
    return controle.invalid && (controle.touched || controle.dirty);
  }

  protected mudar(campo: CampoTexto, evento: Event): void {
    const controle = this.form.controls[campo];
    controle.setValue((evento.target as HTMLInputElement | HTMLSelectElement).value);
    controle.markAsDirty();
  }

  protected escolherTipo(evento: Event): void {
    this.definirTipo((evento.target as HTMLSelectElement).value);
  }

  protected marcarResponderSempre(evento: Event): void {
    this.form.controls.responder_sempre.setValue((evento.target as HTMLInputElement).checked);
  }

  protected salvar(): void {
    if (this.form.invalid || this.enviando() || this.carregando()) return;
    const v = this.form.getRawValue();
    this.enviando.set(true);
    this.erro.set(null);
    // A escrita não é cancelada: fechada a janela, a resposta só dá o aviso.
    this.conversas
      .criar({
        jid: normalizarJid(v.jid),
        apelido: v.apelido.trim() || null,
        destino_tipo: v.destino_tipo,
        destino_id: Number(v.destino_id),
        responder_sempre: v.responder_sempre,
      })
      .subscribe({
        next: ({ conversa, nova }) => {
          this.avisos.sucesso(
            nova ? 'Conversa cadastrada.' : 'Jid já existia; cadastro atualizado.',
          );
          if (this.destroyRef.destroyed) return;
          this.enviando.set(false);
          this.ref.fechar(conversa);
        },
        error: (e: unknown) => {
          const mensagem = mensagemErro(
            e,
            'Não foi possível cadastrar. Confira os campos e tente de novo.',
          );
          if (this.destroyRef.destroyed) {
            this.avisos.erro(e, 'Não foi possível cadastrar. Confira os campos e tente de novo.');
            return;
          }
          this.enviando.set(false);
          this.erro.set(mensagem);
        },
      });
  }

  // Trocar o tipo limpa o destino escolhido: a lista de candidatos é outra.
  private definirTipo(tipo: string): void {
    this.tipoEscolhido.set(tipo);
    this.form.controls.destino_tipo.setValue(tipo);
    this.form.controls.destino_id.setValue('');
  }

  private falhaDestinos(e: unknown): void {
    this.carregando.set(false);
    this.erroDestinos.set(mensagemErro(e, 'Não foi possível carregar os destinos.'));
  }
}
