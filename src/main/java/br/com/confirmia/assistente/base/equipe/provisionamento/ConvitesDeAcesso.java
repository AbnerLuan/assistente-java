package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.email.CotaDeEmail.Classe;
import br.com.confirmia.assistente.base.email.EnvioDeEmail;
import br.com.confirmia.assistente.base.email.ModelosDeEmail;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * O convite da Equipe do painel do cliente por e-mail (spec E): um link de 72 horas e de uso único para a pessoa escolher a própria senha. O token é o mesmo mecanismo da redefinição
 * (32 bytes, só o SHA-256 no banco, {@code equipe.codigo} tipo {@code convite}, no fragmento do link). Quem convida roda na sessão do cliente: gravar, listar e apagar passam pelas funções da V31
 * (só os códigos {@code convite} do próprio cliente); o envio (cota e limites de taxa) e o aceite usam a camada da equipe e por isso ficam <b>fora</b> de transação.
 */
@Component
public class ConvitesDeAcesso {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	static final Duration VALIDADE = Duration.ofHours(72);

	/** O token novo antes de existir no banco: o texto só vai no e-mail; o {@code toString} o esconde de qualquer log. */
	public record Preparado(String token, String hash, OffsetDateTime expiraEm) {

		@Override
		public String toString() {
			return "Preparado[]";
		}
	}

	/** Quem entrou ao aceitar o convite: o que o token de sessão precisa. */
	public record Entrada(long usuarioId, long versaoSessao) {
	}

	private final RepositorioDeCadastro repositorio;
	private final LimitesDeTaxa limites;
	private final EnvioDeEmail envio;
	private final LinksDaConta links;
	private final Clock relogio;

	ConvitesDeAcesso(RepositorioDeCadastro repositorio, LimitesDeTaxa limites, EnvioDeEmail envio, LinksDaConta links, Clock relogio) {
		this.repositorio = repositorio;
		this.limites = limites;
		this.envio = envio;
		this.links = links;
		this.relogio = relogio;
	}

	/** O carteiro está ligado e a cota tem lugar? Confere-se antes de criar qualquer coisa (camada da equipe: fora de transação). */
	public boolean disponivel() {
		return envio.disponivel(Classe.CADASTRO);
	}

	/** Conta a tentativa de convite do responsável (qualquer desfecho): {@code 429} acima do limite por hora. Camada da equipe: fora de transação. */
	public void contarTentativa(long usuarioId) {
		limites.convitePorResponsavel(ContextoDoCliente.exigir().valor(), usuarioId);
	}

	public Preparado preparar() {
		String token = CodigoDeUsoUnico.gerar();
		return new Preparado(token, CodigoDeUsoUnico.hash(token), agora().plus(VALIDADE));
	}

	/** Grava o convite (só o hash) do usuário do cliente da conexão; pode estar dentro da transação que cria o usuário. Devolve o id do código. */
	public long gravar(Preparado convite, long usuarioId) {
		Long id = repositorio.emitirConvite(convite.hash(), usuarioId, convite.expiraEm(), agora());
		if (id == null) {
			throw new IllegalStateException("O usuário do convite não é do cliente da conexão");
		}
		return id;
	}

	/**
	 * Manda o e-mail do convite, fora de transação. {@code 429} no limite de e-mails por endereço, {@code 503 email_indisponivel} se o provedor não entrega; o erro segue e quem chama
	 * decide o que fazer com o código gravado. O token nunca vai para o log.
	 */
	public void enviar(Preparado convite, long codigoId, String nome, String email) {
		if (!disponivel()) {
			throw new ErroHttp(503, EnvioDeEmail.INDISPONIVEL);
		}
		String clinica = repositorio.nomeDoClienteAtual().orElse("sua clínica");
		limites.emailPorEndereco(email);
		envio.enviar(ModelosDeEmail.conviteDaClinica(email, nome, clinica, links.convite(convite.token()), "convite:" + codigoId), Classe.CADASTRO);
	}

	/** Os usuários com convite não usado (vencido também) e o fim do prazo do mais novo. */
	public Map<Long, OffsetDateTime> pendentes() {
		return repositorio.convitesPendentes();
	}

	/** Os convites anteriores a {@code codigoNovo} deixam de valer (o link novo invalida o velho). */
	public void descartarAnteriores(long usuarioId, long codigoNovo) {
		repositorio.apagarConvitesAnterioresA(usuarioId, codigoNovo);
	}

	public void descartarTodos(long usuarioId) {
		repositorio.apagarConvitesDoUsuario(usuarioId);
	}

	/**
	 * Abre o link do convite: grava a senha escolhida (as regras de sempre), tira a troca obrigatória, derruba as sessões abertas, verifica a identidade de e-mail e devolve quem entrou. Rota
	 * pública: o cliente vem do próprio código. {@code 422} se a senha não serve; {@code 410 link_vencido} para qualquer link que não vale (desconhecido, usado, vencido, cancelado, pessoa desativada).
	 */
	public Entrada aceitar(String token, String senha) {
		int tamanho = PythonTexto.tamanho(senha);
		if (tamanho < RedefinicaoDeSenha.MINIMO_DA_SENHA || tamanho > RedefinicaoDeSenha.MAXIMO_DA_SENHA) {
			throw new ErroHttp(422,
					"A senha precisa ter de " + RedefinicaoDeSenha.MINIMO_DA_SENHA + " a " + RedefinicaoDeSenha.MAXIMO_DA_SENHA + " caracteres");
		}
		if (!CodigoDeUsoUnico.formaValida(token)) {
			throw linkVencido();
		}
		String hash = CodigoDeUsoUnico.hash(token);
		OffsetDateTime agora = agora();
		var alvo = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.alvoDoConvite(hash, agora)).orElseThrow(ConvitesDeAcesso::linkVencido);
		var antes = noCliente(alvo.clienteId(), () -> repositorio.usuarioDaSessao(alvo.usuarioId())).orElseThrow(ConvitesDeAcesso::linkVencido);
		if (PythonTexto.casefold(PythonTexto.strip(senha)).equals(PythonTexto.casefold(antes.login()))) {
			throw new ErroHttp(422, "A senha não pode ser igual ao login");
		}
		String novoHash = SenhaScrypt.gerarHash(senha);
		boolean trocou = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.redefinir(hash, novoHash, agora));
		if (!trocou) {
			throw linkVencido();
		}
		var depois = noCliente(alvo.clienteId(), () -> {
			// Os outros convites da pessoa (um reenvio que chegou antes do aceite) deixam de valer: ela já entrou
			repositorio.apagarConvitesDoUsuario(alvo.usuarioId());
			repositorio.verificarIdentidadeDeEmail(alvo.usuarioId(), antes.login(), agora);
			repositorio.registrarEntrada(alvo.usuarioId(), agora);
			return repositorio.usuarioDaSessao(alvo.usuarioId());
		}).orElseThrow(ConvitesDeAcesso::linkVencido);
		LOG.info("Usuário {} do cliente {} aceitou o convite", alvo.usuarioId(), alvo.clienteId());
		return new Entrada(alvo.usuarioId(), depois.versaoSessao());
	}

	private static <T> T noCliente(long cliente, java.util.concurrent.Callable<T> operacao) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> ContextoDoCliente.entrarNoCliente(new IdDoCliente(cliente), operacao));
	}

	private OffsetDateTime agora() {
		return OffsetDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS);
	}

	private static ErroHttp linkVencido() {
		return new ErroHttp(410, "link_vencido");
	}
}
