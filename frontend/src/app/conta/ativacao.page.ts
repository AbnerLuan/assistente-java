import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { CampoDoFormulario, FormularioDeAtivacao, RespostasDoFormulario } from '../core/api';
import { TelaEntrada } from '../shared/entrada/tela-entrada';
import { mensagemErro } from '../shared/erro';
import { ContaService } from './conta.service';

type TipoDeCampo = 'texto' | 'celular' | 'area' | 'faixa' | 'nicho';

interface CampoDaTela {
  nome: CampoDoFormulario;
  rotulo: string;
  tipo: TipoDeCampo;
  obrigatorio: boolean;
  ajuda?: string;
}

interface Passo {
  titulo: string;
  campos: CampoDaTela[];
}

// Spec C, C3 (D9): o formulário de ativação em passos, pensado para o celular (uma coluna, um assunto por vez, o rascunho salvo a cada passo). O último passo pede o aceite dos quatro
// documentos e envia: depois de enviado só a equipe muda, e a pessoa fica na tela de espera.
const PASSOS: Passo[] = [
  {
    titulo: 'Sua clínica',
    campos: [
      { nome: 'nome_da_clinica', rotulo: 'Nome da clínica', tipo: 'texto', obrigatorio: true },
      { nome: 'razao_social', rotulo: 'Razão social', tipo: 'texto', obrigatorio: true },
      { nome: 'documento', rotulo: 'CNPJ ou CPF', tipo: 'texto', obrigatorio: true, ajuda: 'Pode digitar com pontos e traço.' },
      { nome: 'cidade', rotulo: 'Cidade', tipo: 'texto', obrigatorio: true },
    ],
  },
  {
    titulo: 'Atendimento',
    campos: [
      { nome: 'nicho', rotulo: 'Tipo de clínica', tipo: 'nicho', obrigatorio: true },
      { nome: 'whatsapp', rotulo: 'WhatsApp que será conectado', tipo: 'celular', obrigatorio: true, ajuda: 'Com DDD. É o número que o Deu Retorno vai atender.' },
      { nome: 'horario_de_atendimento', rotulo: 'Horário de atendimento', tipo: 'area', obrigatorio: true, ajuda: 'Por exemplo: segunda a sexta, das 9h às 18h.' },
      { nome: 'conversas_por_dia', rotulo: 'Conversas novas por dia', tipo: 'faixa', obrigatorio: true },
    ],
  },
  {
    titulo: 'Serviços',
    campos: [
      { nome: 'servicos_e_precos', rotulo: 'Serviços e preços', tipo: 'area', obrigatorio: true, ajuda: 'Se preferir não divulgar preço no WhatsApp, diga qual é a política.' },
      { nome: 'perguntas_frequentes', rotulo: 'Perguntas que os clientes mais fazem', tipo: 'area', obrigatorio: false },
      { nome: 'como_conheceu', rotulo: 'Como conheceu o Deu Retorno?', tipo: 'texto', obrigatorio: false },
    ],
  },
];

const FAIXAS: { valor: string; rotulo: string }[] = [
  { valor: 'menos_de_10', rotulo: 'Menos de 10' },
  { valor: '10_a_30', rotulo: 'De 10 a 30' },
  { valor: '31_a_100', rotulo: 'De 31 a 100' },
  { valor: 'mais_de_100', rotulo: 'Mais de 100' },
];

@Component({
  selector: 'app-ativacao-page',
  imports: [TelaEntrada, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-tela-entrada titulo="Ativar a conta" subtitulo="Conte um pouco sobre a clínica. Leva poucos minutos e você pode continuar depois.">
      <section class="otz-card" aria-labelledby="ativacao-passo">
        @if (carregando()) {
          <div class="otz-estado" role="status" aria-busy="true"><p class="otz-estado__titulo">Carregando</p></div>
        } @else if (erroCarga(); as mensagem) {
          <div class="otz-estado" role="alert" data-erro-carga>
            <p class="otz-estado__titulo">Não conseguimos abrir o formulário</p>
            <p class="otz-estado__texto">{{ mensagem }}</p>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="carregar()">Tentar de novo</button>
          </div>
        } @else {
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="ativacao-passo" data-titulo-do-passo>{{ titulo() }}</h2>
            <p class="otz-campo__apoio" data-progresso>Passo {{ passo() + 1 }} de {{ total }}</p>
          </div>
          <form class="otz-grade" novalidate (submit)="$event.preventDefault(); continuar()">
            @if (erro(); as mensagem) {
              <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro>
                <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
              </div>
            }
            @if (noPassoDosTermos()) {
              <p class="otz-campo__apoio">Para enviar, leia e aceite cada documento.</p>
              @for (t of aceitesDoEnvio(); track t.documento) {
                <label class="otz-campo__rotulo" data-aceite [attr.data-documento]="t.documento">
                  <input type="checkbox" [checked]="aceitou(t.documento)" (change)="marcar(t.documento, marcado($event))" />
                  Li e aceito
                  <a [routerLink]="['/termos', t.documento, t.versao]" target="_blank" rel="noopener">{{ t.titulo }}</a>
                </label>
              }
            } @else {
              @for (c of camposDoPasso(); track c.nome) {
                <div class="otz-campo" [class.otz-campo--invalido]="invalido(c)">
                  <label class="otz-campo__rotulo" [for]="'campo-' + c.nome">{{ c.rotulo }}{{ c.obrigatorio ? '' : ' (opcional)' }}</label>
                  @switch (c.tipo) {
                    @case ('area') {
                      <textarea class="otz-campo__controle" rows="4" [id]="'campo-' + c.nome" [attr.data-campo]="c.nome" [value]="valor(c.nome)" (input)="digitar(c.nome, valorDe($event))"></textarea>
                    }
                    @case ('faixa') {
                      <select class="otz-campo__controle" [id]="'campo-' + c.nome" [attr.data-campo]="c.nome" (change)="digitar(c.nome, valorDe($event))">
                        <option value="" [selected]="!valor(c.nome)">Escolha</option>
                        @for (f of faixas; track f.valor) {
                          <option [value]="f.valor" [selected]="valor(c.nome) === f.valor">{{ f.rotulo }}</option>
                        }
                      </select>
                    }
                    @case ('nicho') {
                      <select class="otz-campo__controle" [id]="'campo-' + c.nome" [attr.data-campo]="c.nome" (change)="digitar(c.nome, valorDe($event))">
                        <option value="estetica" [selected]="valor(c.nome) !== 'outro'">Estética</option>
                      </select>
                    }
                    @case ('celular') {
                      <input class="otz-campo__controle" type="tel" inputmode="tel" autocomplete="tel" maxlength="30" [id]="'campo-' + c.nome" [attr.data-campo]="c.nome" [value]="valor(c.nome)" (input)="digitar(c.nome, valorDe($event))" />
                    }
                    @default {
                      <input class="otz-campo__controle" maxlength="150" autocomplete="off" [id]="'campo-' + c.nome" [attr.data-campo]="c.nome" [value]="valor(c.nome)" (input)="digitar(c.nome, valorDe($event))" />
                    }
                  }
                  @if (invalido(c)) {
                    <p class="otz-campo__erro"><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>Preencha este campo.</span></p>
                  } @else if (c.ajuda) {
                    <p class="otz-campo__apoio">{{ c.ajuda }}</p>
                  }
                </div>
              }
            }
            <div class="otz-secao__acoes">
              @if (passo() > 0) {
                <button class="otz-botao otz-botao--secundario" type="button" data-voltar [disabled]="salvando()" (click)="voltar()">Voltar</button>
              }
              <button class="otz-botao" type="submit" data-continuar [disabled]="salvando()" [attr.aria-busy]="salvando() ? 'true' : null">
                {{ salvando() ? 'Salvando…' : noPassoDosTermos() ? 'Enviar para aprovação' : 'Continuar' }}
              </button>
            </div>
          </form>
        }
      </section>
      <p class="otz-campo__apoio"><a routerLink="/conta/aguardando">Voltar para a tela de espera</a> · <a href="#" (click)="sair($event)">Sair</a></p>
    </app-tela-entrada>
  `,
})
export class AtivacaoPage {
  private readonly servico = inject(ContaService);
  private readonly router = inject(Router);
  private readonly auth = inject(AuthService);

  protected readonly faixas = FAIXAS;
  // Os passos de campos mais o passo dos termos
  protected readonly total = PASSOS.length + 1;
  protected readonly passo = signal(0);
  protected readonly respostas = signal<RespostasDoFormulario>({ nicho: 'estetica' });
  protected readonly aceitesDoEnvio = signal<FormularioDeAtivacao['aceites_do_envio']>([]);
  private readonly aceitos = signal<Set<string>>(new Set());
  protected readonly carregando = signal(true);
  protected readonly erroCarga = signal<string | null>(null);
  protected readonly salvando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly tentou = signal(false);

  protected readonly noPassoDosTermos = computed(() => this.passo() >= PASSOS.length);
  protected readonly camposDoPasso = computed(() => PASSOS[this.passo()]?.campos ?? []);
  protected readonly titulo = computed(() => (this.noPassoDosTermos() ? 'Termos' : PASSOS[this.passo()].titulo));

  constructor() {
    this.carregar();
  }

  protected carregar(): void {
    this.carregando.set(true);
    this.erroCarga.set(null);
    this.servico.ativacao().subscribe({
      next: (f) => {
        if (f.estado === 'enviado') {
          void this.router.navigateByUrl('/conta/aguardando');
          return;
        }
        this.respostas.set({ nicho: 'estetica', ...f.respostas });
        this.aceitesDoEnvio.set(f.aceites_do_envio);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        this.carregando.set(false);
        this.erroCarga.set(mensagemErro(e, 'Tente de novo em instantes.'));
      },
    });
  }

  protected valor(campo: CampoDoFormulario): string {
    return this.respostas()[campo] ?? '';
  }

  protected valorDe(e: Event): string {
    return (e.target as HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement).value;
  }

  protected marcado(e: Event): boolean {
    return (e.target as HTMLInputElement).checked;
  }

  protected digitar(campo: CampoDoFormulario, valor: string): void {
    this.respostas.update((r) => ({ ...r, [campo]: valor }));
  }

  protected aceitou(documento: string): boolean {
    return this.aceitos().has(documento);
  }

  protected marcar(documento: string, marcado: boolean): void {
    this.aceitos.update((s) => {
      const novo = new Set(s);
      if (marcado) novo.add(documento);
      else novo.delete(documento);
      return novo;
    });
  }

  protected invalido(campo: CampoDaTela): boolean {
    return this.tentou() && campo.obrigatorio && !this.valor(campo.nome).trim();
  }

  protected voltar(): void {
    this.erro.set(null);
    this.tentou.set(false);
    this.passo.update((p) => Math.max(0, p - 1));
  }

  // Cada passo salva o rascunho (o servidor guarda o que vier); o último passo salva e envia
  protected continuar(): void {
    if (this.salvando()) return;
    this.tentou.set(true);
    if (!this.noPassoDosTermos() && this.camposDoPasso().some((c) => this.invalido(c))) {
      this.erro.set('Corrija os campos marcados.');
      return;
    }
    if (this.noPassoDosTermos() && this.aceitesDoEnvio().some((t) => !this.aceitou(t.documento))) {
      this.erro.set('Aceite todos os documentos para enviar.');
      return;
    }
    this.erro.set(null);
    this.salvando.set(true);
    this.servico.salvarAtivacao(this.respostasParaEnviar()).subscribe({
      next: () => {
        if (!this.noPassoDosTermos()) {
          this.salvando.set(false);
          this.tentou.set(false);
          this.passo.update((p) => p + 1);
          return;
        }
        this.enviar();
      },
      error: (e: unknown) => this.falhou(e),
    });
  }

  private enviar(): void {
    const aceites = this.aceitesDoEnvio().map((t) => ({ documento: t.documento, versao: t.versao }));
    this.servico.enviarAtivacao(aceites).subscribe({
      next: () => void this.router.navigateByUrl('/conta/aguardando'),
      error: (e: unknown) => this.falhou(e),
    });
  }

  // O que vai ao servidor: só o que foi escrito (campo vazio sai do rascunho)
  private respostasParaEnviar(): RespostasDoFormulario {
    const saida: RespostasDoFormulario = {};
    for (const [campo, valor] of Object.entries(this.respostas())) {
      if (valor && valor.trim()) saida[campo as CampoDoFormulario] = valor.trim();
    }
    return saida;
  }

  private falhou(e: unknown): void {
    this.salvando.set(false);
    if (e instanceof HttpErrorResponse && e.status === 409) {
      // Já enviado (em outra aba) ou o cliente não está mais pendente: a tela de espera diz o que vale
      void this.router.navigateByUrl('/conta/aguardando');
      return;
    }
    this.erro.set(mensagemErro(e, 'Não foi possível salvar. Tente de novo em instantes.'));
  }

  protected sair(e: Event): void {
    e.preventDefault();
    this.auth.sair();
  }
}
