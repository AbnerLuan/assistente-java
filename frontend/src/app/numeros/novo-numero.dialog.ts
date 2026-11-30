import { ChangeDetectionStrategy, Component, ElementRef, computed, effect, inject, signal } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { LIMITE_NOME, NumeroCriado, PADRAO_INSTANCIA } from '../core/api';
import { StatusService, perfilDoStatus } from '../core/status.service';
import { NumerosService, mensagemNumeros } from './numeros.service';
import { ContaService } from '../conta/conta.service';
import { Apoio } from '../shared/ajuda/apoio';
import { focarPrimeiroErro } from '../shared/foco-erro';
import { JanelaRef } from '../atendimento/dialogo/janela-modal';

// Spec 38, D11: "Loja Centro" vira atend-loja-centro (minúsculas, sem acento, hífen), no máximo 40 caracteres.
export function instanciaDoApelido(apelido: string): string {
  const base = apelido
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '');
  return base ? `atend-${base}`.slice(0, 40).replace(/-+$/, '') : '';
}

// Spec C1, D14: o cliente que não é o da instalação só pode usar instâncias atend-c<id>-N. O servidor diz o prefixo
// (GET /api/conta, prefixo_conexao); o próximo número sai dos nomes que a conta já tem (atend-c7-1 e atend-c7-3 -> 4).
export function proximoComPrefixo(prefixo: string, instancias: string[]): number {
  let maior = 0;
  for (const nome of instancias) {
    if (!nome.startsWith(prefixo)) continue;
    const resto = nome.slice(prefixo.length);
    if (/^\d+$/.test(resto)) maior = Math.max(maior, Number(resto));
  }
  return maior + 1;
}

// Aberto pela JanelaModal; fecha com o número criado e o primeiro QR (ou sem nada, se cancelou).
@Component({
  selector: 'app-novo-numero-dialog',
  imports: [ReactiveFormsModule, Apoio, NgTemplateOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './novo-numero.dialog.css',
  template: `
    <form class="novo-numero" [formGroup]="form" (ngSubmit)="salvar()">
      <div class="novo-numero__cabecalho">
        <h2 class="novo-numero__titulo" id="novo-numero-titulo">Conectar novo número</h2>
        <p class="novo-numero__descricao" id="novo-numero-descricao">
          Cria a conexão e mostra o QR para parear o celular.
        </p>
      </div>

      <ng-template #campoInstancia>
      <div class="otz-campo" [class.otz-campo--invalido]="mostrarErro('instancia')">
        <label class="otz-campo__rotulo" for="novo-numero-instancia">Identificador da conexão</label>
        <input
          class="otz-campo__controle"
          id="novo-numero-instancia"
          formControlName="instancia"
          autocomplete="off"
          required
          maxlength="40"
          placeholder="atend-joao"
          [attr.aria-invalid]="mostrarErro('instancia') ? true : null"
          [attr.aria-describedby]="
            mostrarErro('instancia') ? 'novo-numero-instancia-erro novo-numero-instancia-dica' : 'novo-numero-instancia-dica'
          "
        />
        @if (mostrarErro('instancia')) {
          <p id="novo-numero-instancia-erro" class="otz-campo__erro">
            <i class="pi pi-exclamation-circle" aria-hidden="true"></i>
            @if (form.controls.instancia.hasError('required')) {
              Informe o identificador.
            } @else {
              Use só letras minúsculas, números, - e _ (até 40).
            }
          </p>
        }
        <p id="novo-numero-instancia-dica" class="novo-numero__apoio">
          Não muda depois. No atendimento, use o prefixo <code>atend-</code>.
        </p>
      </div>

      </ng-template>
      <ng-template #campoApelido>
      <div class="otz-campo" [class.otz-campo--invalido]="mostrarErro('apelido')">
        <label class="otz-campo__rotulo" for="novo-numero-apelido">Apelido</label>
        <input
          class="otz-campo__controle"
          id="novo-numero-apelido"
          formControlName="apelido"
          required
          [attr.maxlength]="limiteNome"
          placeholder="João - Vendas"
          [attr.aria-invalid]="mostrarErro('apelido') ? true : null"
          [attr.aria-describedby]="
            mostrarErro('apelido') ? 'novo-numero-apelido-erro novo-numero-apelido-apoio' : 'novo-numero-apelido-apoio'
          "
        />
        @if (mostrarErro('apelido')) {
          <p id="novo-numero-apelido-erro" class="otz-campo__erro">
            <i class="pi pi-exclamation-circle" aria-hidden="true"></i>Informe o apelido.
          </p>
        }
        <app-apoio id="novo-numero-apelido-apoio" chave="numeros.apelido" />
      </div>

      </ng-template>

      @if (noAtendimento()) {
        <!-- Spec 38, D11: o identificador sai do apelido; quem quiser edita nas opções avançadas -->
        <ng-container [ngTemplateOutlet]="campoApelido" />
        <div class="novo-numero__avancado">
          <button
            class="otz-botao otz-botao--secundario"
            type="button"
            data-opcoes-avancadas
            [attr.aria-expanded]="avancado()"
            aria-controls="novo-numero-avancado"
            (click)="avancado.set(!avancado())"
          >
            <i class="pi" [class]="avancado() ? 'pi-chevron-up' : 'pi-chevron-down'" aria-hidden="true"></i>Opções avançadas
          </button>
          @if (!avancado()) {
            <p class="novo-numero__apoio" data-instancia-gerada>
              Identificador da conexão: <code>{{ form.controls.instancia.value || 'atend-…' }}</code>
            </p>
          }
          <div id="novo-numero-avancado" [hidden]="!avancado()">
            <ng-container [ngTemplateOutlet]="campoInstancia" />
          </div>
        </div>
      } @else {
        <ng-container [ngTemplateOutlet]="campoInstancia" />
        <ng-container [ngTemplateOutlet]="campoApelido" />
      }

      @if (erro()) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
        </div>
      }

      <div class="novo-numero__acoes">
        <button class="otz-botao otz-botao--secundario" type="button" (click)="ref.fechar()">Cancelar</button>
        <button
          class="otz-botao"
          type="submit"
          [disabled]="enviando()"
          [attr.aria-busy]="enviando() ? 'true' : null"
        >
          {{ enviando() ? 'Conectando…' : 'Conectar' }}
        </button>
      </div>
    </form>
  `,
})
export class NovoNumeroDialog {
  protected readonly ref = inject<JanelaRef<NumeroCriado | undefined>>(JanelaRef);
  private readonly servico = inject(NumerosService);
  private readonly fb = inject(FormBuilder);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly status = inject(StatusService);
  private readonly conta = inject(ContaService);
  protected readonly noAtendimento = computed(() => perfilDoStatus(this.status.status()) === 'ATENDIMENTO');
  protected readonly avancado = signal(false);

  protected readonly limiteNome = LIMITE_NOME;
  protected readonly form = this.fb.nonNullable.group({
    instancia: ['', [Validators.required, Validators.pattern(PADRAO_INSTANCIA)]],
    apelido: ['', [Validators.required, Validators.pattern(/\S/)]],
  });

  protected readonly enviando = signal(false);
  // Enquanto ninguém mexe no identificador, ele acompanha o apelido (só no ATENDIMENTO)
  private instanciaEditada = false;
  // Spec C1: com o prefixo do cliente conhecido, o identificador é prefixo + número e não acompanha o apelido
  private prefixoFixo: string | null = null;
  private readonly prefixo = signal<string | null>(null);

  constructor() {
    if (this.noAtendimento()) {
      // Sem a resposta (ou com prefixo vazio, o cliente da instalação) o identificador segue o apelido
      this.conta.conta().subscribe({
        next: ({ prefixo_conexao }) => {
          if (prefixo_conexao) this.prefixo.set(prefixo_conexao);
        },
        error: () => undefined,
      });
    }
    // O próximo número usa a lista que estiver carregada: se ela chega (ou muda) depois da conta, o identificador acompanha enquanto ninguém o editou
    effect(() => {
      const prefixo = this.prefixo();
      const lista = this.servico.lista();
      if (!prefixo || this.instanciaEditada) return;
      this.fixarPrefixo(prefixo, proximoComPrefixo(prefixo, lista.map((n) => n.instancia)));
    });
    this.form.controls.instancia.valueChanges.subscribe(() => {
      if (this.form.controls.instancia.dirty) this.instanciaEditada = true;
    });
    this.form.controls.apelido.valueChanges.subscribe((apelido) => {
      if (!this.noAtendimento() || this.instanciaEditada || this.prefixoFixo) return;
      this.form.controls.instancia.setValue(instanciaDoApelido(apelido), { emitEvent: false });
    });
  }
  protected readonly erro = signal<string | null>(null);

  private fixarPrefixo(prefixo: string, proximo: number): void {
    this.prefixoFixo = prefixo;
    this.form.controls.instancia.setValue(`${prefixo}${proximo}`, { emitEvent: false });
  }

  protected mostrarErro(campo: 'instancia' | 'apelido'): boolean {
    const controle = this.form.controls[campo];
    return controle.invalid && (controle.touched || controle.dirty);
  }

  protected salvar(): void {
    if (this.enviando()) return;
    // Spec 37, D1: o botão fica habilitado; com erro, marca os campos, foca o primeiro e avisa (aqui dentro,
    // porque os avisos do app ficam atrás da janela modal).
    if (this.form.invalid) {
      // O identificador pode estar recolhido: abre antes de focar o campo
      if (this.form.controls.instancia.invalid && this.noAtendimento() && !this.avancado()) {
        this.avancado.set(true);
        this.form.markAllAsTouched();
        this.erro.set('Corrija o campo Identificador da conexão');
        setTimeout(() => focarPrimeiroErro(this.form, this.host.nativeElement));
        return;
      }
      const campo = focarPrimeiroErro(this.form, this.host.nativeElement);
      this.erro.set(campo ? `Corrija o campo ${campo}` : 'Corrija os campos marcados.');
      return;
    }
    const v = this.form.getRawValue();
    this.enviando.set(true);
    this.erro.set(null);
    this.servico.conectarNovo({ instancia: v.instancia, apelido: v.apelido.trim() }).subscribe({
      next: (criado) => {
        this.enviando.set(false);
        this.ref.fechar(criado);
      },
      error: (e: unknown) => {
        this.enviando.set(false);
        const detalhe = e instanceof HttpErrorResponse ? (e.error as { detail?: unknown } | null)?.detail : null;
        if (e instanceof HttpErrorResponse && e.status === 409 && detalhe === 'aceite_pendente') {
          this.erro.set('Antes de conectar, o responsável precisa aceitar o termo de conexão do WhatsApp (menu Conta, Termos).');
          return;
        }
        if (e instanceof HttpErrorResponse && (e.status === 403 || e.status === 409) && detalhe === 'limite_de_numeros') {
          this.erro.set('O cliente já está com o limite de números de WhatsApp. Aumente o limite em Acessos do cliente.');
          return;
        }
        this.erro.set(
          e instanceof HttpErrorResponse && e.status === 409
            ? 'Já existe uma conexão com esse identificador, nesta instalação ou no serviço de WhatsApp. Escolha outro.'
            : mensagemNumeros(e, 'Não foi possível criar o número. Confira os campos e tente de novo.'),
        );
      },
    });
  }
}
