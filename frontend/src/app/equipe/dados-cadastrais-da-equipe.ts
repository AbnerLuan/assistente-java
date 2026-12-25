import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  OnInit,
  afterNextRender,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DadosCadastraisDaEquipe, ResultadoDoCep, VersaoDosDados } from '../core/api';
import {
  PAPEIS,
  TIPOS_DE_PESSOA,
  UFS,
  dataDeSaoPaulo,
  documentoLegivel,
  erroDoCep,
  erroDoCpf,
  erroDoDocumentoDoTipo,
  erroDoEmail,
  erroDoTelefone,
  mascararCep,
  mascararCpf,
  mascararTelefone,
  rotuloDoCampo,
  soDigitos,
} from '../shared/dados-cadastrais';
import { documentoSemPontuacao, mascararDocumento } from '../shared/documento/documento';
import { mensagemErro } from '../shared/erro';
import { whatsappLegivel } from '../shared/formatos-da-equipe';
import { focarPrimeiroErro } from '../shared/foco-erro';
import { ID_DA_INSTALACAO } from '../core/nome-do-cliente';
import { EquipeService } from './equipe.service';
import { SeloDadosIncompletosComponent } from './selo-dados-incompletos';

type Tipo = 'texto' | 'tipo' | 'papel' | 'uf' | 'documento' | 'telefone' | 'cpf' | 'cep' | 'email';
interface CampoDoGrupo {
  campo: string;
  tipo: Tipo;
}
interface Grupo {
  id: string;
  titulo: string;
  campos: CampoDoGrupo[];
}

const GRUPOS: Grupo[] = [
  {
    id: 'negocio',
    titulo: 'Dados do negócio',
    campos: [{ campo: 'nome_do_negocio', tipo: 'texto' }],
  },
  {
    id: 'responsavel',
    titulo: 'Responsável',
    campos: [
      { campo: 'responsavel_nome', tipo: 'texto' },
      { campo: 'responsavel_papel', tipo: 'papel' },
      { campo: 'responsavel_telefone', tipo: 'telefone' },
      { campo: 'responsavel_email', tipo: 'email' },
      { campo: 'responsavel_cpf', tipo: 'cpf' },
    ],
  },
  {
    id: 'cobranca',
    titulo: 'Dados de cobrança',
    campos: [
      { campo: 'tipo_pessoa', tipo: 'tipo' },
      { campo: 'nome_legal', tipo: 'texto' },
      { campo: 'documento', tipo: 'documento' },
      { campo: 'cep', tipo: 'cep' },
      { campo: 'logradouro', tipo: 'texto' },
      { campo: 'numero', tipo: 'texto' },
      { campo: 'complemento', tipo: 'texto' },
      { campo: 'bairro', tipo: 'texto' },
      { campo: 'cidade', tipo: 'texto' },
      { campo: 'uf', tipo: 'uf' },
      { campo: 'email_fiscal', tipo: 'email' },
    ],
  },
];

const ORIGENS: Record<string, string> = {
  painel: 'painel do cliente',
  equipe: 'equipe',
  aprovacao: 'aprovação do cadastro',
  migracao: 'migração',
};
const MENSAGENS_DO_CEP: Record<string, string> = {
  nao_encontrado: 'CEP não encontrado. Preencha o endereço à mão.',
  indisponivel: 'A busca de CEP está indisponível agora. Preencha o endereço à mão.',
};

// Spec D, D3: os dados cadastrais do cliente na ficha da equipe. Três grupos editáveis (mesmas validações do servidor; a equipe pode trocar tipo e CPF/CNPJ mesmo com pagamento confirmado),
// o histórico das versões com antes → depois e o aviso do Asaas com "Tentar de novo". Nada daqui vai a log nem a armazenamento do navegador.
@Component({
  selector: 'app-dados-cadastrais-da-equipe',
  imports: [SeloDadosIncompletosComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: block;
      grid-column: 1 / -1;
      min-width: 0;
    }
    .dc__grupos {
      display: grid;
      gap: var(--otz-space-lg);
      grid-template-columns: repeat(auto-fit, minmax(min(20rem, 100%), 1fr));
    }
    .dc__grupo {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-sm);
      min-width: 0;
    }
    .dc__dl {
      display: grid;
      grid-template-columns: auto 1fr;
      gap: var(--otz-space-xs) var(--otz-space-md);
      margin: 0;
    }
    .dc__dl dt {
      color: var(--otz-color-text-secondary);
    }
    .dc__dl dd {
      margin: 0;
      overflow-wrap: anywhere;
    }
    /* Celular: rótulo em cima do valor, como nos outros cartões da ficha */
    @media (max-width: 44.999rem) {
      .dc__dl {
        grid-template-columns: minmax(0, 1fr);
        gap: var(--otz-space-none);
      }
      .dc__dl dd {
        margin-bottom: var(--otz-space-xs);
      }
    }
    .dc__lista {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-xs);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .dc__versao-botao {
      all: unset;
      cursor: pointer;
      text-decoration: underline;
    }
    .dc__versao-botao:focus-visible {
      outline: 2px solid currentColor;
    }
  `,
  template: `
    <section class="otz-card" aria-labelledby="ficha-dados" data-bloco="dados">
      <div class="otz-secao__cabecalho">
        <h2 class="otz-secao__titulo" id="ficha-dados">Dados cadastrais</h2>
        @if (dados(); as d) {
          <app-selo-dados-incompletos [faltando]="demonstracao() ? null : d.faltando" />
        }
      </div>

      @if (erro(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-dados>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      }
      @if (feito(); as m) {
        <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-dados-salvos>
          <i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ m }}</span>
        </div>
      }

      @if (dados(); as d) {
        @if (d.asaas.pendente) {
          <div class="otz-mensagem otz-mensagem--aviso" role="alert" data-asaas-pendente>
            <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
            <span
              >Não atualizado no Asaas. Os dados foram salvos aqui, mas o Asaas ainda tem os
              anteriores.</span
            >
            <button
              type="button"
              class="otz-botao otz-botao--secundario"
              data-tentar-de-novo
              [disabled]="tentando()"
              (click)="tentarDeNovo()"
            >
              Tentar de novo
            </button>
          </div>
        }

        <div class="dc__grupos">
          @for (g of grupos; track g.id) {
            <form
              class="dc__grupo"
              [attr.data-grupo]="g.id"
              novalidate
              [attr.aria-labelledby]="'dc-titulo-' + g.id"
              (submit)="$event.preventDefault(); salvar(g)"
            >
              <div class="otz-secao__cabecalho">
                <h3 class="otz-secao__titulo" [id]="'dc-titulo-' + g.id">{{ g.titulo }}</h3>
              </div>

              @if (editando() === g.id) {
                @if (erroDoGrupo(); as e) {
                  <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-grupo>
                    <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
                  </div>
                }
                @for (c of camposDe(g); track c.campo) {
                  <div class="otz-campo" [class.otz-campo--invalido]="!!errosDeCampo()[c.campo]">
                    <label class="otz-campo__rotulo" [for]="'dc-' + c.campo">{{
                      rotuloDoGrupo(c.campo)
                    }}</label>
                    @switch (c.tipo) {
                      @case ('tipo') {
                        <select
                          class="otz-campo__controle"
                          [id]="'dc-' + c.campo"
                          [attr.aria-invalid]="errosDeCampo()[c.campo] ? true : null"
                          [attr.aria-describedby]="descrito(c.campo)"
                          (change)="digitar(c, $event)"
                        >
                          <option value="" [selected]="!valor(c.campo)">Escolha</option>
                          @for (t of tipos; track t.valor) {
                            <option [value]="t.valor" [selected]="valor(c.campo) === t.valor">
                              {{ t.rotulo }}
                            </option>
                          }
                        </select>
                      }
                      @case ('papel') {
                        <select
                          class="otz-campo__controle"
                          [id]="'dc-' + c.campo"
                          [attr.aria-invalid]="errosDeCampo()[c.campo] ? true : null"
                          [attr.aria-describedby]="descrito(c.campo)"
                          (change)="digitar(c, $event)"
                        >
                          <option value="" [selected]="!valor(c.campo)">Escolha</option>
                          @for (p of papeis; track p.valor) {
                            <option [value]="p.valor" [selected]="valor(c.campo) === p.valor">
                              {{ p.rotulo }}
                            </option>
                          }
                        </select>
                      }
                      @case ('uf') {
                        <select
                          class="otz-campo__controle"
                          [id]="'dc-' + c.campo"
                          [attr.aria-invalid]="errosDeCampo()[c.campo] ? true : null"
                          [attr.aria-describedby]="descrito(c.campo)"
                          (change)="digitar(c, $event)"
                        >
                          <option value="" [selected]="!valor(c.campo)">Escolha</option>
                          @for (u of ufs; track u) {
                            <option [value]="u" [selected]="valor(c.campo) === u">{{ u }}</option>
                          }
                        </select>
                      }
                      @default {
                        <input
                          class="otz-campo__controle"
                          [id]="'dc-' + c.campo"
                          autocomplete="off"
                          [attr.inputmode]="modoDeEntrada(c.tipo)"
                          [value]="valor(c.campo)"
                          [attr.aria-invalid]="errosDeCampo()[c.campo] ? true : null"
                          [attr.aria-describedby]="descrito(c.campo)"
                          (input)="digitar(c, $event)"
                        />
                      }
                    }
                    @if (c.campo === 'cep' && mensagemDoCep(); as m) {
                      <p class="otz-campo__ajuda" role="status" data-cep-estado>{{ m }}</p>
                    }
                    @if (errosDeCampo()[c.campo]; as e) {
                      <p class="otz-campo__erro" [id]="'dc-erro-' + c.campo">
                        <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                        ><span>{{ e }}</span>
                      </p>
                    }
                  </div>
                }
                <div class="otz-secao__acoes">
                  <button class="otz-botao" type="submit" data-salvar [disabled]="salvando()">
                    Salvar
                  </button>
                  <button
                    class="otz-botao otz-botao--secundario"
                    type="button"
                    data-cancelar
                    [disabled]="salvando()"
                    (click)="cancelar()"
                  >
                    Cancelar
                  </button>
                </div>
              } @else {
                <dl class="dc__dl">
                  @for (c of camposDe(g); track c.campo) {
                    <dt>{{ rotuloDoGrupo(c.campo) }}</dt>
                    <dd [attr.data-campo]="c.campo">
                      @if (c.campo === 'responsavel_telefone' && !dado(d, c.campo) && telefoneDoFormulario()) {
                        <span data-telefone-do-formulario>{{ telefoneLegivel() }}</span>{{ ' ' }}<span class="otz-campo__ajuda">(do formulário de ativação)</span>
                      } @else {
                        {{ legivel(c.campo, dado(d, c.campo)) }}
                      }
                    </dd>
                  }
                </dl>
                <div class="otz-secao__acoes">
                  <button
                    class="otz-botao otz-botao--secundario"
                    type="button"
                    data-editar
                    [disabled]="editando() !== null"
                    (click)="editar(g, d)"
                  >
                    Editar
                  </button>
                </div>
              }
            </form>
          }
        </div>

        <h3 class="otz-secao__titulo" id="dc-historico">Histórico de alterações</h3>
        @if (d.historico.length) {
          <ol class="dc__lista" data-historico aria-labelledby="dc-historico">
            @for (v of d.historico; track v.versao; let i = $index) {
              <li data-versao [attr.data-numero]="v.versao">
                <button
                  type="button"
                  class="dc__versao-botao"
                  data-abrir-versao
                  [attr.aria-expanded]="aberta() === v.versao"
                  (click)="alternar(v.versao)"
                >
                  Versão {{ v.versao }} · {{ quando(v) }} · {{ quem(v) }} · {{ origem(v) }}
                </button>
                @if (aberta() === v.versao) {
                  @if (v.campos_alterados.length) {
                    <dl class="dc__dl" data-alteracoes>
                      @for (campo of v.campos_alterados; track campo) {
                        <dt>{{ rotulo(campo) }}</dt>
                        <dd [attr.data-alterado]="campo">
                          {{ legivel(campo, antes(d, i, campo)) }} →
                          {{ legivel(campo, v.dados[campo]) }}
                        </dd>
                      }
                    </dl>
                  } @else {
                    <p class="otz-campo__ajuda" data-sem-alteracoes>
                      Nenhum campo mudou em relação à versão anterior.
                    </p>
                  }
                }
              </li>
            }
          </ol>
        } @else {
          <p data-sem-historico>Ainda não há dados cadastrais gravados para este cliente.</p>
        }
      } @else if (!erro()) {
        <p role="status" data-carregando-dados>Carregando…</p>
      }
    </section>
  `,
})
export class DadosCadastraisDaEquipeComponent implements OnInit {
  private readonly equipe = inject(EquipeService);
  private readonly destruida = inject(DestroyRef);
  private readonly host = inject(ElementRef<HTMLElement>);
  private readonly injetor = inject(Injector);

  readonly clienteId = input.required<number>();
  // Spec X, lote 4, X16: a conta de demonstração não tem cadastro a preencher: sem o selo "Dados incompletos"
  protected readonly demonstracao = computed(() => this.clienteId() === ID_DA_INSTALACAO);
  // U13: quando os dados cadastrais não têm o telefone do responsável, vale o do formulário de ativação (só para exibir; nada é copiado para o banco)
  readonly telefoneDoFormulario = input<string | null>(null);

  protected readonly grupos = GRUPOS;
  protected readonly tipos = TIPOS_DE_PESSOA;
  protected readonly papeis = PAPEIS;
  protected readonly ufs = UFS;

  protected readonly dados = signal<DadosCadastraisDaEquipe | null>(null);
  protected readonly erro = signal<string | null>(null);
  protected readonly feito = signal<string | null>(null);
  protected readonly editando = signal<string | null>(null);
  protected readonly form = signal<Record<string, string>>({});
  protected readonly errosDeCampo = signal<Record<string, string>>({});
  protected readonly erroDoGrupo = signal<string | null>(null);
  protected readonly salvando = signal(false);
  protected readonly tentando = signal(false);
  protected readonly aberta = signal<number | null>(null);
  private readonly estadoDoCep = signal<
    'buscando' | 'achado' | 'nao_encontrado' | 'indisponivel' | null
  >(null);
  protected readonly mensagemDoCep = computed(() => {
    const e = this.estadoDoCep();
    return e === 'buscando' ? 'Buscando o CEP…' : e ? (MENSAGENS_DO_CEP[e] ?? null) : null;
  });
  private codigoIbge: string | null = null;
  private cepBuscado = '';

  ngOnInit(): void {
    this.carregar();
  }

  private carregar(): void {
    this.equipe
      .dadosCadastrais(this.clienteId())
      .pipe(takeUntilDestroyed(this.destruida))
      .subscribe({
        next: (d) => {
          this.dados.set(d);
          this.erro.set(null);
        },
        error: (e: unknown) =>
          this.erro.set(
            e instanceof HttpErrorResponse && e.status === 404
              ? 'Dados cadastrais indisponíveis para este cliente.'
              : mensagemErro(e, 'Não foi possível carregar os dados cadastrais.'),
          ),
      });
  }

  protected rotulo = rotuloDoCampo;

  // O tipo que vale para os rótulos: o que está sendo editado ou, fora disso, o gravado
  private tipoAtual(): string | null {
    return (
      (this.editando() === 'cobranca' ? this.form()['tipo_pessoa'] : null) ||
      (this.dados()?.dados?.tipo_pessoa ?? null)
    );
  }

  // O CPF do responsável só existe para Empresa; para pessoa física não aparece nem é enviado
  protected camposDe(g: Grupo): CampoDoGrupo[] {
    return g.campos.filter(
      (c) => c.campo !== 'responsavel_cpf' || this.dados()?.dados?.tipo_pessoa === 'juridica',
    );
  }

  protected rotuloDoGrupo(campo: string): string {
    const tipo = this.tipoAtual();
    if (campo === 'nome_legal')
      return tipo === 'fisica'
        ? 'Nome completo'
        : tipo === 'juridica'
          ? 'Razão social'
          : 'Nome legal';
    if (campo === 'documento')
      return tipo === 'fisica' ? 'CPF' : tipo === 'juridica' ? 'CNPJ' : 'CPF ou CNPJ';
    if (campo === 'responsavel_cpf') return 'CPF do responsável (opcional)';
    return rotuloDoCampo(campo);
  }

  protected descrito(campo: string): string | null {
    return this.errosDeCampo()[campo] ? 'dc-erro-' + campo : null;
  }

  // Depois que a tela pintou o aria-invalid, leva o foco ao primeiro campo com erro
  private focarOErro(): void {
    afterNextRender(() => focarPrimeiroErro(null, this.host.nativeElement as HTMLElement), {
      injector: this.injetor,
    });
  }

  protected modoDeEntrada(tipo: Tipo): string | null {
    return tipo === 'telefone' || tipo === 'cep' || tipo === 'cpf'
      ? 'numeric'
      : tipo === 'email'
        ? 'email'
        : null;
  }

  protected dado(d: DadosCadastraisDaEquipe, campo: string): string | null {
    return (d.dados as Record<string, string | null>)[campo] ?? null;
  }

  protected telefoneLegivel(): string {
    return whatsappLegivel(this.telefoneDoFormulario());
  }

  protected valor(campo: string): string {
    return this.form()[campo] ?? '';
  }

  // O valor guardado como a pessoa lê (máscara de CPF/CNPJ, telefone, CEP; tipo e papel pelo nome)
  protected legivel(campo: string, valor: string | null): string {
    if (valor === null || valor === '') return '—';
    switch (campo) {
      case 'documento':
        return documentoLegivel(valor);
      case 'responsavel_telefone':
        return mascararTelefone(valor);
      case 'responsavel_cpf':
        return mascararCpf(valor);
      case 'cep':
        return mascararCep(valor);
      case 'tipo_pessoa':
        return TIPOS_DE_PESSOA.find((t) => t.valor === valor)?.rotulo ?? valor;
      case 'responsavel_papel':
        return PAPEIS.find((p) => p.valor === valor)?.rotulo ?? valor;
      default:
        return valor;
    }
  }

  protected editar(g: Grupo, d: DadosCadastraisDaEquipe): void {
    const f: Record<string, string> = {};
    for (const c of this.camposDe(g)) {
      const v = this.dado(d, c.campo);
      f[c.campo] = !v
        ? ''
        : c.tipo === 'tipo' || c.tipo === 'papel' || c.tipo === 'uf'
          ? v
          : this.legivel(c.campo, v);
    }
    this.codigoIbge = d.dados.codigo_ibge;
    this.cepBuscado = soDigitos(f['cep'] ?? '', 8);
    this.estadoDoCep.set(null);
    this.form.set(f);
    this.errosDeCampo.set({});
    this.erroDoGrupo.set(null);
    this.feito.set(null);
    this.editando.set(g.id);
  }

  protected cancelar(): void {
    this.editando.set(null);
    this.errosDeCampo.set({});
    this.erroDoGrupo.set(null);
    this.estadoDoCep.set(null);
  }

  protected digitar(c: CampoDoGrupo, e: Event): void {
    const alvo = e.target as HTMLInputElement | HTMLSelectElement;
    let v = alvo.value;
    switch (c.tipo) {
      case 'documento':
        v = mascararDocumento(v);
        break;
      case 'telefone':
        v = mascararTelefone(v);
        break;
      case 'cpf':
        v = mascararCpf(v);
        break;
      case 'cep':
        v = mascararCep(v);
        break;
    }
    if (alvo instanceof HTMLInputElement && alvo.value !== v) alvo.value = v;
    this.form.update((f) => ({ ...f, [c.campo]: v }));
    if (this.errosDeCampo()[c.campo]) this.errosDeCampo.update((er) => ({ ...er, [c.campo]: '' }));
    if (c.tipo === 'cep') {
      this.codigoIbge = null; // o código era do CEP anterior
      this.buscarCep(soDigitos(v, 8));
    }
  }

  // CEP completo: busca o endereço; não encontrado ou fora do ar deixa os campos abertos e dá para salvar à mão
  private buscarCep(cep: string): void {
    if (cep.length !== 8) {
      this.cepBuscado = '';
      this.estadoDoCep.set(null);
      return;
    }
    if (cep === this.cepBuscado) return;
    this.cepBuscado = cep;
    this.estadoDoCep.set('buscando');
    this.equipe
      .cep(cep)
      .pipe(takeUntilDestroyed(this.destruida))
      .subscribe({
        next: (r) => this.aplicarCep(cep, r),
        error: () => this.aplicarCep(cep, { estado: 'indisponivel' }),
      });
  }

  private aplicarCep(cep: string, r: ResultadoDoCep): void {
    if (cep !== this.cepBuscado) return; // o CEP mudou enquanto a busca andava
    this.estadoDoCep.set(r.estado);
    if (r.estado !== 'achado') {
      this.codigoIbge = null;
      return;
    }
    this.codigoIbge = r.codigo_ibge;
    this.form.update((f) => ({
      ...f,
      logradouro: r.logradouro,
      bairro: r.bairro,
      cidade: r.cidade,
      uf: r.uf,
    }));
    queueMicrotask(() => document.getElementById('dc-numero')?.focus());
  }

  // As mesmas regras do servidor: campo vazio nunca é erro (salvar parcial vale), campo preenchido errado é
  private validar(g: Grupo): Record<string, string> {
    const f = this.form();
    const erros: Record<string, string> = {};
    for (const c of this.camposDe(g)) {
      const v = (f[c.campo] ?? '').trim();
      let e: string | null = null;
      if (c.tipo === 'documento') e = erroDoDocumentoDoTipo(f['tipo_pessoa'] || null, v);
      else if (c.tipo === 'telefone') e = erroDoTelefone(v);
      else if (c.tipo === 'email') e = erroDoEmail(v);
      else if (c.tipo === 'cep') e = erroDoCep(v);
      else if (c.tipo === 'cpf') e = erroDoCpf(v);
      if (e) erros[c.campo] = e;
    }
    return erros;
  }

  private corpo(g: Grupo): Record<string, string> {
    const f = this.form();
    const corpo: Record<string, string> = {};
    for (const c of this.camposDe(g)) {
      const v = (f[c.campo] ?? '').trim();
      corpo[c.campo] =
        c.tipo === 'documento'
          ? documentoSemPontuacao(v)
          : c.tipo === 'telefone'
            ? soDigitos(v, 11)
            : c.tipo === 'cpf'
              ? soDigitos(v, 11)
              : c.tipo === 'cep'
                ? soDigitos(v, 8)
                : v;
    }
    if (g.id === 'cobranca') corpo['codigo_ibge'] = this.codigoIbge ?? '';
    return corpo;
  }

  protected salvar(g: Grupo): void {
    if (this.salvando()) return;
    const erros = this.validar(g);
    this.errosDeCampo.set(erros);
    if (Object.keys(erros).length) {
      this.erroDoGrupo.set('Corrija os campos marcados.');
      this.focarOErro();
      return;
    }
    this.erroDoGrupo.set(null);
    this.salvando.set(true);
    this.equipe.salvarDadosCadastrais(this.clienteId(), this.corpo(g)).subscribe({
      next: () => {
        this.salvando.set(false);
        this.editando.set(null);
        this.feito.set('Dados salvos.');
        this.recarregar();
      },
      error: (e: unknown) => {
        this.salvando.set(false);
        this.mostrarErro(e);
      },
    });
  }

  // 422 do servidor: o campo indicado em loc recebe a mensagem; o resto vai no topo do grupo
  private mostrarErro(e: unknown): void {
    const detalhe =
      e instanceof HttpErrorResponse && e.status === 422
        ? (e.error as { detail?: unknown } | null)?.detail
        : undefined;
    if (Array.isArray(detalhe)) {
      const porCampo: Record<string, string> = {};
      for (const item of detalhe as { loc?: unknown[]; msg?: unknown }[]) {
        const campo = Array.isArray(item?.loc) ? item.loc[1] : undefined;
        if (typeof campo === 'string' && typeof item.msg === 'string')
          porCampo[campo] = item.msg.replace(/^Value error, /, '');
      }
      if (Object.keys(porCampo).length) {
        this.errosDeCampo.set(porCampo);
        this.erroDoGrupo.set('Corrija os campos marcados.');
        this.focarOErro();
        return;
      }
    }
    if (e instanceof HttpErrorResponse && e.status === 409) {
      // O grupo continua aberto e o que foi digitado fica; a leitura de fundo traz a versão nova
      this.erroDoGrupo.set(
        'Os dados mudaram enquanto você editava. Atualizamos os dados da tela; confira o que digitou e salve de novo.',
      );
      this.recarregar();
      return;
    }
    this.erroDoGrupo.set(mensagemErro(e, 'Não foi possível salvar os dados.'));
  }

  private recarregar(): void {
    this.carregar();
  }

  protected tentarDeNovo(): void {
    if (this.tentando()) return;
    this.tentando.set(true);
    this.feito.set(null);
    this.equipe.atualizarNoAsaas(this.clienteId()).subscribe({
      next: () => {
        this.tentando.set(false);
        this.erro.set(null);
        this.feito.set('Atualizado no Asaas.');
        this.recarregar();
      },
      error: (e: unknown) => {
        this.tentando.set(false);
        this.erro.set(this.erroDoAsaas(e));
      },
    });
  }

  private erroDoAsaas(e: unknown): string {
    const status = e instanceof HttpErrorResponse ? e.status : 0;
    if (status === 409) return 'Este cliente não está ligado ao Asaas.';
    if (status === 404) return 'O Asaas está desligado nesta instalação.';
    if (status === 502 || status === 0)
      return 'O Asaas não respondeu agora. Tente de novo em alguns minutos.';
    return mensagemErro(e, 'Não foi possível atualizar o Asaas agora.');
  }

  protected alternar(versao: number): void {
    this.aberta.update((a) => (a === versao ? null : versao));
  }

  // O histórico vem da mais nova para a mais antiga: a anterior de i é a i + 1
  protected antes(d: DadosCadastraisDaEquipe, i: number, campo: string): string | null {
    const anterior = d.historico[i + 1]?.dados as Record<string, string | null> | undefined;
    return anterior?.[campo] ?? null;
  }

  protected quando(v: VersaoDosDados): string {
    return dataDeSaoPaulo(v.criado_em);
  }

  protected quem(v: VersaoDosDados): string {
    if (v.alterado_por_tipo === 'equipe')
      return v.alterado_por_login ? `por ${v.alterado_por_login} (equipe)` : 'pela equipe';
    return v.alterado_por_tipo === 'cliente' ? 'pelo cliente' : 'pelo sistema';
  }

  protected origem(v: VersaoDosDados): string {
    return `origem: ${ORIGENS[v.origem] ?? v.origem}`;
  }
}
