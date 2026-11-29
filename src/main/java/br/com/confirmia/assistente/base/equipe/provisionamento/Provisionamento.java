package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Locale;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.email.CotaDeEmail.Classe;
import br.com.confirmia.assistente.base.email.EnvioDeEmail;
import br.com.confirmia.assistente.base.email.ModelosDeEmail;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;

/**
 * O provisionamento do cliente (spec C, C1, D11, D12 e D22). {@link #criarPelaEquipe} cria o cliente, o primeiro usuário dele e o libera; {@link #liberar} é o
 * pedaço que a aprovação da C3 reaproveita (situação, permissões do responsável, quem aprovou, auditoria no cliente). A criação é uma função só do banco ({@code equipe.criar_cliente_completo}), numa
 * transação: o cliente, o usuário, as permissões, a ativação, a auditoria e a situação {@code ativo} entram juntos ou nada entra. A senha temporária só existe na memória até a resposta: no banco vai o hash, e
 * nem a auditoria nem o log a levam.
 */
@Component
@EnableConfigurationProperties(PropriedadesDaConta.class)
public class Provisionamento {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final SecureRandom ALEATORIO = new SecureRandom();
	/** A rota que originou a criação, como a auditoria a grava no cliente novo. */
	static final String ROTA_DA_CRIACAO = "/api/equipe/clientes";
	private static final long CONVITE_VALIDO_POR_HORAS = 72;

	/**
	 * O que a equipe recebe: os ids, o login e a senha temporária (mostrada uma vez). Com o e-mail ligado e o convite enviado (spec C, C2, D12) a senha temporária é {@code null}:
	 * ninguém a conhece, e a pessoa define a própria pelo link.
	 */
	public record ClienteCriado(long clienteId, long usuarioId, String login, @Nullable String senhaTemporaria) {

		@Override
		public String toString() {
			return "ClienteCriado[clienteId=" + clienteId + ", usuarioId=" + usuarioId + "]";
		}
	}

	private final RepositorioDeAtivacao ativacoes;
	private final PropriedadesDaConta propriedades;
	private final JdbcClient jdbc;
	private final Clock relogio;
	private final RepositorioDeCadastro cadastros;
	private final EnvioDeEmail envio;
	private final LinksDaConta links;

	Provisionamento(RepositorioDeAtivacao ativacoes, PropriedadesDaConta propriedades, JdbcClient jdbc, Clock relogio, RepositorioDeCadastro cadastros,
			EnvioDeEmail envio, LinksDaConta links) {
		this.ativacoes = ativacoes;
		this.propriedades = propriedades;
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.cadastros = cadastros;
		this.envio = envio;
		this.links = links;
	}

	/** Os nichos que a conta aceita (D9). */
	public java.util.List<String> nichos() {
		return propriedades.nichos();
	}

	/**
	 * Cria o cliente {@code nome}, a conta com o {@code nicho} e o primeiro usuário (login = {@code email}, {@code trocar_senha}), e o libera. {@code 409} se o login
	 * já é de um usuário de qualquer cliente ou da equipe (nada é criado nesse caso).
	 */
	public ClienteCriado criarPelaEquipe(String nome, String nicho, String nomeDoResponsavel, String email) {
		SessaoDaEquipe membro = ContextoDoCliente.equipe().orElseThrow(() -> new IllegalStateException("Só a sessão da equipe cria clientes"));
		if (loginEmUso(email)) {
			throw loginJaUsado();
		}
		String senha = gerarSenhaTemporaria();
		String hash = SenhaScrypt.gerarHash(senha);
		String momento = agora();
		try {
			// Tudo numa função só do banco, numa transação só: qualquer falha desfaz o conjunto (nada fica preso num cliente encerrado) e o e-mail repetido de uma
			// corrida perde sem deixar cliente (o gatilho do login serializa por login e recusa com 23505)
			var criado = ContextoDoCliente
					.naCamadaDaEquipe(() -> ativacoes.criarCompleto(nome, nicho, email, nomeDoResponsavel, hash, momento, membro.membroId(),
							Sessao.PREFIXO_DA_EQUIPE + membro.login(), grade()));
			LOG.info("Cliente {} criado pela equipe (usuário {})", criado.clienteId(), criado.usuarioId());
			boolean convidado = convidar(criado.clienteId(), criado.usuarioId(), nomeDoResponsavel, email);
			return new ClienteCriado(criado.clienteId(), criado.usuarioId(), email, convidado ? null : senha);
		}
		catch (DuplicateKeyException loginDeOutro) {
			throw loginJaUsado();
		}
	}

	/**
	 * Libera o cliente {@code pendente} (D11): dá ao responsável as permissões da D13, grava quem aprovou e quando, põe a linha na auditoria do cliente e muda a
	 * situação para {@code ativo}. Tudo numa função só do banco ({@code equipe.liberar_cliente}), que confere {@code pendente} antes de gravar qualquer coisa: uma
	 * recusa concorrente ou uma falha no meio não deixa o cliente meio liberado. {@code 409} se o cliente não está pendente. Roda na camada da equipe.
	 */
	public void liberar(long clienteId, SessaoDaEquipe membro) {
		ContextoDoCliente.naCamadaDaEquipe(() -> {
			if (ativacoes.porCliente(clienteId).isEmpty()) {
				throw new ErroHttp(404, "Cliente não encontrado");
			}
			if (!ativacoes.liberar(clienteId, membro.membroId(), Sessao.PREFIXO_DA_EQUIPE + membro.login(), agora(), grade())) {
				throw new ErroHttp(409, "O cliente não está pendente ou já foi aprovado ou recusado");
			}
			return null;
		});
	}

	/**
	 * A aprovação do cadastro (spec C, C3, D10): a mesma liberação de {@link #liberar} (permissões da D13, quem aprovou, auditoria, situação {@code ativo}) e, na mesma transação do
	 * banco ({@code equipe.aprovar_cliente}), a conta de cobrança com a razão social e o documento do formulário. {@code 404} se o cliente não existe; {@code 409} se não está pendente
	 * ou a ativação já foi decidida (aprovar e recusar ao mesmo tempo: uma ganha, a outra recebe isto).
	 */
	void aprovar(long clienteId, SessaoDaEquipe membro, String razaoSocial, String documento, String emailDeCobranca, @Nullable String nomeDaClinica) {
		ContextoDoCliente.naCamadaDaEquipe(() -> {
			if (ativacoes.porCliente(clienteId).isEmpty()) {
				throw new ErroHttp(404, "Cliente não encontrado");
			}
			if (!ativacoes.aprovar(clienteId, membro.membroId(), Sessao.PREFIXO_DA_EQUIPE + membro.login(), agora(), grade(), razaoSocial, documento,
					emailDeCobranca)) {
				throw new ErroHttp(409, "O cliente não está pendente ou já foi aprovado ou recusado");
			}
			// Spec Q1 (A1): o cliente nasceu com o nome da pessoa; a partir da aprovação ele se chama como a clínica (cliente criado pela equipe mantém o nome dela)
			if (nomeDaClinica != null && !nomeDaClinica.isBlank()) {
				ativacoes.nomearPelaClinica(clienteId, nomeDaClinica);
			}
			LOG.info("Cliente {} aprovado", clienteId);
			return null;
		});
	}

	/**
	 * A recusa do cadastro (D10): o cliente vira {@code encerrado}, o motivo fica só em {@code equipe.ativacao} e a auditoria do cliente ganha a linha. {@code 404} se não existe;
	 * {@code 409} se não está pendente ou já foi decidido. O motivo nunca vai a ninguém além da equipe.
	 */
	void recusar(long clienteId, SessaoDaEquipe membro, String motivo) {
		ContextoDoCliente.naCamadaDaEquipe(() -> {
			if (ativacoes.porCliente(clienteId).isEmpty()) {
				throw new ErroHttp(404, "Cliente não encontrado");
			}
			if (!ativacoes.recusar(clienteId, Sessao.PREFIXO_DA_EQUIPE + membro.login(), agora(), motivo)) {
				throw new ErroHttp(409, "O cliente não está pendente ou já foi aprovado ou recusado");
			}
			LOG.info("Cliente {} recusado", clienteId);
			return null;
		});
	}

	// --- apoio ---

	/**
	 * O convite por e-mail no lugar da senha temporária (spec C, C2, D12), válido por 72 horas, com o e-mail ligado. Verdadeiro se o convite saiu. Sem e-mail, sem cota ou com o provedor
	 * fora, falso: a equipe recebe a senha temporária, como na C1 (o cliente já está criado e a pessoa precisa entrar).
	 */
	private boolean convidar(long clienteId, long usuarioId, String nome, String email) {
		// Só com o cadastro aberto: o link do convite passa pela rota pública de redefinição, que responde 404 com a chave desligada (a produção tem a EMAIL_API_KEY e a chave fechada)
		if (!propriedades.cadastroAberto() || !envio.ligado()) {
			return false;
		}
		OffsetDateTime agora = OffsetDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS);
		String token = CodigoDeUsoUnico.gerar();
		long codigoId = ContextoDoCliente.naCamadaDaEquipe(() -> cadastros.inserirCodigo("convite", CodigoDeUsoUnico.hash(token), null, clienteId, usuarioId,
				agora.plusHours(CONVITE_VALIDO_POR_HORAS), agora));
		try {
			envio.enviar(ModelosDeEmail.convite(email, nome, links.senha(token), "convite:" + codigoId), Classe.CADASTRO);
			return true;
		}
		catch (ErroHttp semEmail) {
			ContextoDoCliente.naCamadaDaEquipe(() -> {
				cadastros.apagarCodigo(codigoId);
				return null;
			});
			LOG.warn("Convite do cliente {} não saiu: a equipe recebe a senha temporária", clienteId);
			return false;
		}
	}

	/** A grade de permissões do responsável (D13) como JSON {@code {"funcao":"nivel"}}. */
	private String grade() {
		var grade = new StringBuilder("{");
		propriedades.grade()
				.forEach((funcao, nivel) -> grade.append(grade.length() > 1 ? "," : "").append('"').append(funcao).append("\":\"").append(nivel).append('"'));
		return grade.append('}').toString();
	}

	/** O login já é de um usuário de qualquer cliente ou de um membro da equipe? As duas perguntas atravessam o RLS por função do resolvedor. */
	private boolean loginEmUso(String login) {
		return ContextoDoCliente
				.global(() -> jdbc.sql("SELECT cliente_do_login(?) IS NOT NULL OR login_da_equipe(?)").params(login, login).query(Boolean.class).single());
	}

	private static ErroHttp loginJaUsado() {
		return new ErroHttp(409, "Já existe um usuário com esse login");
	}

	private String agora() {
		return LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}

	/** 16 caracteres de [A-Za-z0-9_-], com pelo menos uma maiúscula (nunca igual ao login, que é minúsculo): a mesma regra da senha provisória dos usuários. */
	private static String gerarSenhaTemporaria() {
		while (true) {
			byte[] bytes = new byte[12];
			ALEATORIO.nextBytes(bytes);
			String senha = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
			if (!senha.toLowerCase(Locale.ROOT).equals(senha)) {
				return senha;
			}
		}
	}
}
