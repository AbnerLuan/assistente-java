package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.cliente.ResolvedorDoCliente;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.google.IdentidadeDoGoogle;
import br.com.confirmia.assistente.base.seguranca.RegistroDeAcessos;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.termos.DocumentoDeTermo;
import br.com.confirmia.assistente.base.termos.DocumentosVigentes;

/**
 * O que o banco guarda do "Entrar com Google" (spec C, C4, D7 e D16). O retorno do Google marca o {@code state} como usado (uso único no banco, não só no cookie) e grava o
 * <b>código de troca</b>: 32 bytes aleatórios, 60 s, só o SHA-256 em {@code equipe.codigo} (tipo {@code google}), preso a um pré-cadastro com o {@code sub} e o e-mail que o Google
 * confirmou. A troca decide, nesta ordem:
 * <ol>
 * <li>o {@code sub} já está ligado a um usuário: a sessão dele;
 * <li>o e-mail é o de uma identidade {@code email} <b>verificada</b>: liga o Google a esse usuário (o Google também verificou o e-mail, D7) e abre a sessão; se o usuário já tem
 * outro Google, ou está inativo, ou o cliente está encerrado, recusa e nada se liga;
 * <li>o e-mail é login de um usuário sem identidade verificada ou de um membro da equipe: {@code 409 conta_existente} (nunca se liga por um e-mail sem prova);
 * <li>e-mail novo: sem aceites, {@code 409 aceite_pendente}; com os aceites, nasce o cliente {@code pendente} pela mesma função da verificação do e-mail ({@code equipe.verificar_cadastro}:
 * entra na fila da C3), com uma senha aleatória que ninguém conhece, as identidades {@code email} e {@code google} verificadas e os aceites com o IP e o momento.
 * </ol>
 * O código é consumido por {@code UPDATE ... WHERE usado_em IS NULL}: uso único mesmo entre duas instâncias; só o {@code 409 aceite_pendente} o deixa valendo (a tela repete a troca com
 * os aceites). Os limites da D16 (10 por IP por minuto no retorno e na troca; no cliente novo, também o de cadastros por IP e o total do dia) vêm antes do scrypt.
 */
@Component
public class EntradaComGoogle {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final long VALIDADE_DO_CODIGO_EM_SEGUNDOS = 60;
	/** O código do usuário novo, depois do 409 {@code aceite_pendente}: tempo de ler e aceitar os termos. Quem já tem conta segue com 60 s. */
	public static final java.time.Duration VIDA_DO_CODIGO_DO_USUARIO_NOVO = java.time.Duration.ofMinutes(10);
	private static final int LIMITE_DO_NOME = 100;
	private static final String MARCA_AUTORITATIVO = "a";
	private static final String MARCA_COMUM = "n";
	static final String CODIGO_INVALIDO = "codigo_invalido";

	/** O que a troca devolve: a sessão a abrir ou os termos que faltam. */
	public sealed interface Troca permits Sessao, AceitePendente {
	}

	/** O usuário que entrou, a versão da sessão dele e o cliente e o login que o registro de acesso (spec J, D4) grava. */
	public record Sessao(long usuarioId, long versaoSessao, long clienteId, String login) implements Troca {
	}

	/** Usuário novo sem aceites: os documentos que a tela mostra e que a próxima troca precisa trazer aceitos. */
	public record AceitePendente(List<DocumentoDeTermo> documentos) implements Troca {
	}

	private final RepositorioDeCadastro repositorio;
	private final LimitesDeTaxa limites;
	private final AceitesDoCadastro aceitesDoCadastro;
	private final DocumentosVigentes termos;
	private final PropriedadesDaConta propriedades;
	private final TransactionTemplate transacao;
	private final Clock relogio;
	private final RegistroDeAcessos acessos;

	EntradaComGoogle(RepositorioDeCadastro repositorio, LimitesDeTaxa limites, AceitesDoCadastro aceitesDoCadastro, DocumentosVigentes termos,
			PropriedadesDaConta propriedades, TransactionTemplate transacao, Clock relogio, RegistroDeAcessos acessos) {
		this.repositorio = repositorio;
		this.limites = limites;
		this.aceitesDoCadastro = aceitesDoCadastro;
		this.termos = termos;
		this.propriedades = propriedades;
		this.transacao = transacao;
		this.relogio = relogio;
		this.acessos = acessos;
	}

	/** O limite do retorno do Google por IP ({@code 429} com {@code Retry-After}), conferido antes de qualquer outra coisa. */
	public void limiteDoRetorno(@Nullable String ip) {
		limites.retornoDoGoogle(ip == null ? "?" : ip);
	}

	/** Marca o {@code state} como usado; falso se já tinha sido (o mesmo retorno repetido). */
	public boolean usarState(String state, long expiraEmSegundos) {
		OffsetDateTime agora = agora();
		String hash = CodigoDeUsoUnico.hash("state:" + state);
		try {
			ContextoDoCliente.naCamadaDaEquipe(() -> {
				repositorio.marcarStateUsado(hash, agora, OffsetDateTime.ofInstant(Instant.ofEpochSecond(expiraEmSegundos), relogio.getZone()));
				return null;
			});
			return true;
		}
		catch (DuplicateKeyException repetido) {
			return false;
		}
	}

	/** O código de troca (vai no fragmento da URL) e o vínculo (vai no cookie {@code __Host-dr_troca} do mesmo navegador). */
	public record Guardado(String codigo, String vinculo) {

		@Override
		public String toString() {
			return "Guardado[]";
		}
	}

	/**
	 * Grava o pré-cadastro da identidade conferida e devolve o código de troca e o vínculo ao navegador. No banco fica só o SHA-256 de {@code <marca>:código.vínculo}: o código sozinho, sem o
	 * cookie do navegador que fez o retorno, não acha linha (login CSRF: quem recebe só o link {@code #c=} não entra na conta de quem o mandou). A marca é {@code a} quando o e-mail é
	 * autoritativo para o Google (gmail.com, googlemail.com ou {@code hd} igual ao domínio) e {@code n} no resto; a troca tenta as duas e fica com a que achou linha.
	 */
	public Guardado guardar(IdentidadeDoGoogle identidade) {
		OffsetDateTime agora = agora();
		String codigo = CodigoDeUsoUnico.gerar();
		String vinculo = CodigoDeUsoUnico.gerar();
		String marca = autoritativo(identidade) ? MARCA_AUTORITATIVO : MARCA_COMUM;
		String nome = recortar(identidade.nome());
		ContextoDoCliente.naCamadaDaEquipe(() -> {
			long cadastro = repositorio.inserirCadastroDoGoogle(nome, minusculo(identidade.email()), identidade.sub(), agora);
			repositorio.inserirCodigo("google", CodigoDeUsoUnico.hash(marca + ":" + codigo + "." + vinculo), cadastro, null, null,
					agora.plusSeconds(VALIDADE_DO_CODIGO_EM_SEGUNDOS), agora);
			return null;
		});
		return new Guardado(codigo, vinculo);
	}

	/** O e-mail é autoritativo para o Google: conta Gmail, ou Workspace cujo {@code hd} é o domínio do e-mail. Num domínio próprio sem {@code hd} o e-mail pode ser de quem só o controla. */
	static boolean autoritativo(IdentidadeDoGoogle identidade) {
		String email = minusculo(identidade.email());
		String dominio = email.substring(email.lastIndexOf('@') + 1);
		return "gmail.com".equals(dominio) || "googlemail.com".equals(dominio)
				|| (identidade.hd() != null && identidade.hd().strip().toLowerCase(Locale.ROOT).equals(dominio));
	}

	/** Os documentos que o usuário novo aceita na tela do Google (os do cadastro, na versão vigente). */
	public List<DocumentoDeTermo> documentosDoCadastro() {
		return AceitesDoCadastro.DOCUMENTOS.stream().map(termos::vigente).flatMap(Optional::stream).toList();
	}

	/**
	 * A troca do código de uso único (ver a descrição da classe). {@code 429} acima de 10 por IP por minuto; {@code 410 codigo_invalido} se o código não vale (desconhecido,
	 * vencido, já usado); {@code 401} se o usuário está inativo ou o cliente encerrado; {@code 409} {@code conta_existente} ou {@code google_ja_ligado}; {@code 422} se os aceites não
	 * servem ou o e-mail não pode ser login; {@code 503 cadastro_indisponivel} acima do total diário.
	 */
	public Troca trocar(String codigo, @Nullable String vinculo, @Nullable List<AceitesDoCadastro.AceiteDoPedido> aceites, @Nullable String ip,
			@Nullable String agente) {
		var resultado = trocarSemRegistro(codigo, vinculo, aceites, ip, agente);
		if (resultado instanceof Sessao sessao) {
			// A sessão que a rota emite em seguida é um acesso: o registro do Marco Civil (spec J, D4), pelo mesmo serviço do login e da verificação do e-mail
			OffsetDateTime agora = agora();
			ContextoDoCliente.executar(new IdDoCliente(sessao.clienteId()), () -> {
				acessos.registrar(sessao.usuarioId(), sessao.login(), ip == null ? "" : ip);
				// Quem entrou com o Google entrou: a lista da equipe não diz "Ainda não entrou" (spec U5, lote 7, U21d)
				try {
					repositorio.registrarEntrada(sessao.usuarioId(), agora);
				}
				catch (RuntimeException falha) {
					// A data da última entrada é informativa: a falha nunca cancela a sessão já decidida
					LOG.warn("Último login do usuário {} não gravado ({})", sessao.usuarioId(), falha.getClass().getSimpleName());
				}
			});
		}
		return resultado;
	}

	private Troca trocarSemRegistro(String codigo, @Nullable String vinculo, @Nullable List<AceitesDoCadastro.AceiteDoPedido> aceites, @Nullable String ip,
			@Nullable String agente) {
		limites.trocaDoGoogle(ip == null ? "?" : ip);
		if (!CodigoDeUsoUnico.formaValida(codigo) || vinculo == null || !CodigoDeUsoUnico.formaValida(vinculo)) {
			throw new ErroHttp(410, CODIGO_INVALIDO);
		}
		OffsetDateTime agora = agora();
		var guardado = ContextoDoCliente.naCamadaDaEquipe(() -> {
			var autoritativo = repositorio.codigoDoGoogleValido(CodigoDeUsoUnico.hash(MARCA_AUTORITATIVO + ":" + codigo + "." + vinculo), true, agora);
			return autoritativo.isPresent() ? autoritativo
					: repositorio.codigoDoGoogleValido(CodigoDeUsoUnico.hash(MARCA_COMUM + ":" + codigo + "." + vinculo), false, agora);
		}).orElseThrow(() -> new ErroHttp(410, CODIGO_INVALIDO));
		Optional<Long> clienteDoSub = ContextoDoCliente.global(() -> repositorio.clienteDaIdentidade("google", guardado.sub()));
		if (clienteDoSub.isPresent()) {
			consumir(guardado, agora);
			long usuario = noCliente(clienteDoSub.get(), () -> repositorio.usuarioDaIdentidade("google", guardado.sub()))
					.orElseThrow(() -> new ErroHttp(410, CODIGO_INVALIDO));
			return concluir(guardado, clienteDoSub.get(), usuario);
		}
		Optional<Long> clienteDoEmail = ContextoDoCliente.global(() -> repositorio.clienteDaIdentidade(guardado.email()));
		if (clienteDoEmail.isPresent()) {
			consumir(guardado, agora);
			if (!guardado.emailAutoritativo()) {
				// Domínio próprio sem hd: o e-mail pode ser de quem só controla o domínio; nunca se liga por ele (o vínculo pela conta logada é de outra entrega)
				apagar(guardado);
				LOG.info("Entrada com Google recusada: e-mail não autoritativo para o Google numa conta existente");
				throw new ErroHttp(409, "conta_existente");
			}
			return ligarAoDoEmail(guardado, clienteDoEmail.get(), agora);
		}
		if (ContextoDoCliente.global(() -> repositorio.emailTemConta(guardado.email()))) {
			consumir(guardado, agora);
			apagar(guardado);
			LOG.info("Entrada com Google recusada: o e-mail já é login de uma conta sem e-mail verificado");
			throw new ErroHttp(409, "conta_existente");
		}
		return criar(guardado, aceites, ip, agente, agora);
	}

	private Sessao ligarAoDoEmail(RepositorioDeCadastro.CodigoDoGoogle guardado, long cliente, OffsetDateTime agora) {
		long usuario = noCliente(cliente, () -> repositorio.usuarioDoEmailVerificado(guardado.email())).orElseThrow(() -> new ErroHttp(410, CODIGO_INVALIDO));
		// Confere o usuário e o cliente antes de ligar: um usuário inativo ou de cliente encerrado nunca ganha identidade nova
		Sessao sessao = concluirSemApagar(cliente, usuario);
		try {
			noCliente(cliente, () -> {
				repositorio.ligarGoogle(usuario, guardado.sub(), agora);
				return null;
			});
		}
		catch (DuplicateKeyException jaTemOutro) {
			apagar(guardado);
			LOG.warn("Entrada com Google recusada: o usuário {} já tem outro Google ligado", usuario);
			throw new ErroHttp(409, "google_ja_ligado");
		}
		apagar(guardado);
		LOG.info("Google ligado ao usuário {} (e-mail verificado dos dois lados)", usuario);
		return sessao;
	}

	private Troca criar(RepositorioDeCadastro.CodigoDoGoogle guardado, @Nullable List<AceitesDoCadastro.AceiteDoPedido> aceites, @Nullable String ip,
			@Nullable String agente, OffsetDateTime agora) {
		if (EmailDeLogin.normalizar(guardado.email()) == null) {
			throw new ErroHttp(422,
					"Este e-mail não serve de login: use outra conta Google, de 3 a 60 caracteres, letras sem acento, dígitos e . _ @ - (sem +)");
		}
		if (aceites == null || aceites.isEmpty()) {
			// Só este código (usuário novo, ainda não usado) ganha 10 min para os termos; quem já tem conta nunca chega aqui
			ContextoDoCliente.naCamadaDaEquipe(() -> {
				repositorio.estenderCodigo(guardado.codigoId(), agora, agora.plus(VIDA_DO_CODIGO_DO_USUARIO_NOVO));
				return null;
			});
			return new AceitePendente(documentosDoCadastro());
		}
		String aceitesJson = aceitesDoCadastro.conferirEmJson(aceites, agora);
		// Os limites do cadastro novo antes do scrypt: o total do dia por último, como no pré-cadastro
		limites.cadastroPorIp(ip == null ? "?" : ip);
		limites.cadastroNoDia();
		String senhaHash = SenhaScrypt.gerarHash(CodigoDeUsoUnico.gerar());
		String internoToken = CodigoDeUsoUnico.gerar();
		String interno = CodigoDeUsoUnico.hash(internoToken);
		String nicho = propriedades.nichos().getFirst();
		RepositorioDeCadastro.Verificado criado;
		try {
			Optional<RepositorioDeCadastro.Verificado> feito = ContextoDoCliente.naCamadaDaEquipe(() -> Objects.requireNonNull(transacao.execute(status -> {
				if (!repositorio.consumirCodigo(guardado.codigoId(), agora)) {
					return Optional.<RepositorioDeCadastro.Verificado>empty();
				}
				repositorio.inserirCodigo("verificacao", interno, guardado.cadastroId(), null, null, agora.plusMinutes(1), agora);
				return repositorio.verificar(interno, senhaHash, agora, nicho, aceitesJson, ip, cortar(agente));
			})));
			criado = feito.orElseThrow(() -> new ErroHttp(410, CODIGO_INVALIDO));
		}
		catch (DuplicateKeyException emailJaVirouConta) {
			// Outra conta nasceu com este e-mail no meio do caminho: nada nasce aqui, e o código volta a valer só até vencer
			LOG.warn("Entrada com Google recusada: o e-mail já virou conta");
			throw new ErroHttp(409, "conta_existente");
		}
		try {
			noCliente(criado.clienteId(), () -> {
				repositorio.ligarGoogle(criado.usuarioId(), guardado.sub(), agora);
				return null;
			});
		}
		catch (DuplicateKeyException subLigadoNoMeioDoCaminho) {
			LOG.warn("Entrada com Google: o cliente {} nasceu, mas o sub já estava ligado a outra conta", criado.clienteId());
			throw new ErroHttp(409, "google_ja_ligado");
		}
		LOG.info("Entrada com Google: cliente {} pendente criado (usuário {})", criado.clienteId(), criado.usuarioId());
		return concluirSemApagar(criado.clienteId(), criado.usuarioId());
	}

	/** Sessão de quem já tinha o Google ligado; o pré-cadastro do código sai (a identidade que importa já está no cliente). */
	private Sessao concluir(RepositorioDeCadastro.CodigoDoGoogle guardado, long cliente, long usuario) {
		var sessao = concluirSemApagar(cliente, usuario);
		apagar(guardado);
		return sessao;
	}

	private Sessao concluirSemApagar(long cliente, long usuario) {
		var situacao = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.situacaoDoCliente(cliente));
		var dados = noCliente(cliente, () -> repositorio.usuarioDaSessao(usuario));
		if (situacao.isEmpty() || ResolvedorDoCliente.ClienteResolvido.ENCERRADO.equals(situacao.get()) || dados.isEmpty() || !dados.get().ativo()) {
			throw new ErroHttp(401, "conta_indisponivel");
		}
		return new Sessao(usuario, dados.get().versaoSessao(), cliente, dados.get().login());
	}

	private void consumir(RepositorioDeCadastro.CodigoDoGoogle guardado, OffsetDateTime agora) {
		boolean primeiro = Boolean.TRUE.equals(ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.consumirCodigo(guardado.codigoId(), agora)));
		if (!primeiro) {
			throw new ErroHttp(410, CODIGO_INVALIDO);
		}
	}

	private void apagar(RepositorioDeCadastro.CodigoDoGoogle guardado) {
		ContextoDoCliente.naCamadaDaEquipe(() -> {
			repositorio.apagarCadastro(guardado.cadastroId());
			return null;
		});
	}

	private <T> T noCliente(long cliente, java.util.concurrent.Callable<T> operacao) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> ContextoDoCliente.entrarNoCliente(new IdDoCliente(cliente), operacao));
	}

	private OffsetDateTime agora() {
		return OffsetDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS);
	}

	private static String minusculo(String email) {
		return email.strip().toLowerCase(Locale.ROOT);
	}

	private static String recortar(String nome) {
		String limpo = nome.strip();
		return limpo.codePointCount(0, limpo.length()) <= LIMITE_DO_NOME ? limpo : limpo.substring(0, limpo.offsetByCodePoints(0, LIMITE_DO_NOME));
	}

	private static @Nullable String cortar(@Nullable String texto) {
		if (texto == null || texto.codePointCount(0, texto.length()) <= 300) {
			return texto;
		}
		return texto.substring(0, texto.offsetByCodePoints(0, 300));
	}
}
