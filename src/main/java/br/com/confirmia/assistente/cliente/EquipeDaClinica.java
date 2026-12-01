package br.com.confirmia.assistente.cliente;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.email.EnvioDeEmail;
import br.com.confirmia.assistente.base.equipe.provisionamento.ConvitesDeAcesso;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.limites.LimitesDoCliente;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.seguranca.Sessao;

/**
 * A equipe da clínica (spec P, P4, D16): o responsável convida, muda o perfil, desativa e gera senha nova para os usuários do próprio cliente. As regras que o painel não pode
 * ser a única a guardar ficam aqui: nunca se concede nem se mexe no que está acima do que a pessoa mesma tem, ninguém se desativa nem se rebaixa, o último responsável fica,
 * o limite de usuários ativos vale, e um id de outro cliente não existe (o RLS esconde a linha: 404). O convite é por e-mail (spec E): a pessoa escolhe a própria senha pelo link, e
 * nenhuma senha provisória aparece; a senha temporária de {@code novaSenha} (de quem já entrou) vai uma vez na resposta e nunca para log, auditoria nem banco (só o hash).
 */
@Component
@NoPerfilAtendimento
class EquipeDaClinica {

	private static final String NAO_ENCONTRADO = "Usuário não encontrado";
	private static final SecureRandom ALEATORIO = new SecureRandom();

	/**
	 * Uma pessoa da equipe na lista. {@code pode_desativar} (spec U5, lote 7, U21c): falso para quem já está desativada e para a única pessoa responsável ativa da conta (o 409
	 * {@code ultimo_responsavel} de {@link #atualizar} continua valendo no servidor); a tela só mostra "Desativar" quando é verdadeiro.
	 */
	@JsonPropertyOrder({"id", "nome", "login", "perfil", "ativo", "ultimo_login_em", "convite_pendente", "convite_expira_em", "pode_desativar"})
	record Pessoa(long id, String nome, String login, String perfil, boolean ativo, @JsonProperty("ultimo_login_em") @Nullable String ultimoLoginEm,
			@JsonProperty("convite_pendente") boolean convitePendente, @JsonProperty("convite_expira_em") @Nullable String conviteExpiraEm,
			@JsonProperty("pode_desativar") boolean podeDesativar) {
	}

	/** O convite enviado (spec E): só o e-mail e o aviso de que saiu. Nenhuma senha, nenhum token. */
	@JsonPropertyOrder({"email", "enviado"})
	record Convite(String email, boolean enviado) {
	}

	private static final String CONVITE_NAO_ENCONTRADO = "Convite não encontrado";

	private final RepositorioDaEquipeDaClinica repositorio;
	private final Permissoes permissoes;
	private final LimitesDoCliente limites;
	private final TransactionTemplate transacao;
	private final ConvitesDeAcesso convites;

	EquipeDaClinica(RepositorioDaEquipeDaClinica repositorio, Permissoes permissoes, LimitesDoCliente limites, TransactionTemplate transacao,
			ConvitesDeAcesso convites) {
		this.repositorio = repositorio;
		this.permissoes = permissoes;
		this.limites = limites;
		this.transacao = transacao;
		this.convites = convites;
	}

	java.util.List<Pessoa> listar() {
		var pendentes = convites.pendentes();
		var usuarios = repositorio.listar();
		// O perfil de cada pessoa e a contagem de responsáveis ativos saem uma vez por listagem (nada de consulta por linha)
		var perfis = new java.util.HashMap<Long, String>();
		int responsaveisAtivos = 0;
		for (var u : usuarios) {
			String perfil = PerfisDaEquipe.perfilDe(permissoes.efetivas(u.id()));
			perfis.put(u.id(), perfil);
			if (u.ativo() && PerfisDaEquipe.RESPONSAVEL.equals(perfil)) {
				responsaveisAtivos++;
			}
		}
		int total = responsaveisAtivos;
		return usuarios.stream().map(u -> pessoa(u, pendentes, java.util.Objects.requireNonNull(perfis.get(u.id())), total)).toList();
	}

	/** O que a transação do convite criou: o usuário e o código do convite. */
	private record Criado(long usuarioId, long codigoId) {
	}

	/**
	 * Convida por e-mail (spec E): cria o usuário ativo com a grade do perfil e uma senha que ninguém conhece, grava o convite (só o hash do token) e manda o link. Sem e-mail o convite não
	 * existe: {@code 503 email_indisponivel} e nada fica criado (se não der nem para desfazer, {@code 503 convite_pendente_sem_envio}: a pessoa fica pendente, para reenviar). E-mail que já é
	 * conta de outro cliente ou da equipe da operação dá {@code 409 email_ja_tem_conta}; toda tentativa conta no limite de convites por responsável por hora (D6).
	 */
	Convite convidar(Sessao ator, String nome, String email, String perfil) {
		var grade = PerfisDaEquipe.grade(perfil);
		exigirConviteDoResponsavel(ator);
		convites.contarTentativa(ator.usuarioId() == null ? 0 : ator.usuarioId());
		if (!convites.disponivel()) {
			throw new ErroHttp(503, EnvioDeEmail.INDISPONIVEL);
		}
		var preparado = convites.preparar();
		String hash = SenhaScrypt.gerarHash(gerarSenhaTemporaria());
		Criado criado;
		try {
			criado = transacao.execute(status -> {
				repositorio.travarEquipe();
				// A autorização é conferida já com o cliente travado: uma desativação ou um rebaixamento simultâneo do ator ou do que ele concede já valeu
				exigirAutorizado(ator);
				if (!PerfisDaEquipe.cabeEm(grade, doAtor(ator))) {
					throw acimaDoSeu();
				}
				if (repositorio.loginNestaEquipe(email)) {
					throw loginJaUsado();
				}
				if (repositorio.ativos() >= limites.usuarios()) {
					throw new ErroHttp(409, "limite_de_usuarios");
				}
				if (repositorio.emailTemConta(email)) {
					throw emailJaTemConta();
				}
				long id = repositorio.criar(email, nome, hash, grade);
				if (id == 0) {
					throw emailJaTemConta();
				}
				return new Criado(id, convites.gravar(preparado, id));
			});
		}
		catch (org.springframework.dao.DuplicateKeyException loginDeOutro) {
			// Corrida com o gatilho do login único entre as camadas (V10): o login nasceu em outro lado entre a conferência e o INSERT
			throw emailJaTemConta();
		}
		try {
			convites.enviar(preparado, java.util.Objects.requireNonNull(criado).codigoId(), nome, email);
		}
		catch (RuntimeException semEmail) {
			if (!desfazerConvite(criado.usuarioId())) {
				// Nem desfazer deu: a pessoa e o código seguem lá (pendente, com o link que não saiu). Nunca se diz "nada criado" sem ser verdade
				throw new ErroHttp(503, "convite_pendente_sem_envio");
			}
			throw semEmail;
		}
		return new Convite(email, true);
	}

	/**
	 * Reenvia o convite pendente: o link novo entra e os anteriores saem na mesma transação, antes do envio (nunca dois links valendo). Se o e-mail falha, a pessoa segue pendente com um
	 * link que ninguém recebeu: o responsável reenvia de novo.
	 */
	Convite reenviar(Sessao ator, long id) {
		exigirConviteDoResponsavel(ator);
		var preparado = convites.preparar();
		record Alvo(String nome, String login, long codigoId) {
		}
		Alvo alvo = transacao.execute(status -> {
			repositorio.travarEquipe();
			exigirAutorizado(ator);
			var usuario = repositorio.obter(id).orElseThrow(() -> new ErroHttp(404, NAO_ENCONTRADO));
			exigirPendente(id);
			if (!PerfisDaEquipe.cabeEm(permissoes.efetivas(id), doAtor(ator))) {
				throw acimaDoSeu();
			}
			long codigo = convites.gravar(preparado, id);
			convites.descartarAnteriores(id, codigo);
			return new Alvo(usuario.nome(), usuario.login(), codigo);
		});
		var gravado = java.util.Objects.requireNonNull(alvo);
		convites.enviar(preparado, gravado.codigoId(), gravado.nome(), gravado.login());
		return new Convite(gravado.login(), true);
	}

	/** Cancela o convite pendente: a pessoa, que nunca entrou, sai da equipe, e o e-mail pode ser convidado de novo. */
	void cancelarConvite(Sessao ator, long id) {
		transacao.executeWithoutResult(status -> {
			repositorio.travarEquipe();
			exigirAutorizado(ator);
			if (repositorio.obter(id).isEmpty()) {
				throw new ErroHttp(404, NAO_ENCONTRADO);
			}
			exigirPendente(id);
			if (ator.usuarioId() != null && ator.usuarioId() == id) {
				throw new ErroHttp(409, "proprio_responsavel");
			}
			var gradeDoAlvo = permissoes.efetivas(id);
			if (!PerfisDaEquipe.cabeEm(gradeDoAlvo, doAtor(ator))) {
				throw acimaDoSeu();
			}
			if (PerfisDaEquipe.RESPONSAVEL.equals(PerfisDaEquipe.perfilDe(gradeDoAlvo)) && repositorio.responsaveisAtivosAlemDe(id) == 0) {
				throw new ErroHttp(409, "ultimo_responsavel");
			}
			convites.descartarTodos(id);
			repositorio.apagarUsuario(id);
		});
	}

	/** O e-mail não saiu: o usuário e o convite recém-criados somem numa transação só. Falso se não deu (nada mudou: a pessoa segue pendente). */
	private boolean desfazerConvite(long usuarioId) {
		try {
			transacao.executeWithoutResult(status -> {
				repositorio.travarEquipe();
				convites.descartarTodos(usuarioId);
				repositorio.apagarUsuario(usuarioId);
			});
			return true;
		}
		catch (RuntimeException semDesfazer) {
			org.slf4j.LoggerFactory.getLogger("assistente").warn("Convite do usuário {} não desfeito depois da falha do e-mail", usuarioId);
			return false;
		}
	}

	private void exigirPendente(long id) {
		if (!convites.pendentes().containsKey(id)) {
			throw new ErroHttp(404, CONVITE_NAO_ENCONTRADO);
		}
	}

	/**
	 * O e-mail e a cota rodam na camada da equipe, que não abre dentro de uma sessão de acesso: a equipe da operação ("ver como" em editar) não convida por aqui, e o responsável da
	 * clínica é quem convida, reenvia e cancela.
	 */
	private static void exigirConviteDoResponsavel(Sessao ator) {
		if (ator.dono()) {
			throw new ErroHttp(403, "convite_so_do_responsavel");
		}
	}

	/** Muda o nome, o perfil ou o ativo (nulo = não muda). */
	Pessoa atualizar(Sessao ator, long id, @Nullable String nome, @Nullable String perfil, @Nullable Boolean ativo) {
		transacao.executeWithoutResult(status -> {
			repositorio.travarEquipe();
			exigirAutorizado(ator);
			var alvo = repositorio.obter(id).orElseThrow(() -> new ErroHttp(404, NAO_ENCONTRADO));
			var gradeDoAlvo = permissoes.efetivas(id);
			String perfilDoAlvo = PerfisDaEquipe.perfilDe(gradeDoAlvo);
			boolean ehEle = ator.usuarioId() != null && ator.usuarioId() == id;
			boolean responsavel = PerfisDaEquipe.RESPONSAVEL.equals(perfilDoAlvo);
			String novoPerfil = perfil != null && !perfil.equals(perfilDoAlvo) ? perfil : null;
			boolean muda = novoPerfil != null;
			if (novoPerfil != null && !PerfisDaEquipe.CONCEDIVEIS.contains(novoPerfil)) {
				// "responsavel" só vale para quem já é (sem mudança): a conta é quem faz o responsável
				throw new ErroHttp(422, "O perfil " + novoPerfil + " não se concede por aqui");
			}
			boolean desativa = alvo.ativo() && Boolean.FALSE.equals(ativo);
			boolean reativa = !alvo.ativo() && Boolean.TRUE.equals(ativo);
			boolean rebaixa = muda && responsavel;
			if (ehEle && (Boolean.FALSE.equals(ativo) || rebaixa)) {
				throw new ErroHttp(409, "proprio_responsavel");
			}
			var doAtor = doAtor(ator);
			if (!ehEle && !PerfisDaEquipe.cabeEm(gradeDoAlvo, doAtor)) {
				throw acimaDoSeu();
			}
			Map<String, String> novaGrade = null;
			if (novoPerfil != null) {
				novaGrade = PerfisDaEquipe.grade(novoPerfil);
				if (!PerfisDaEquipe.cabeEm(novaGrade, doAtor)) {
					throw acimaDoSeu();
				}
			}
			if (responsavel && (desativa || rebaixa) && alvo.ativo() && repositorio.responsaveisAtivosAlemDe(id) == 0) {
				throw new ErroHttp(409, "ultimo_responsavel");
			}
			if (reativa && repositorio.ativos() >= limites.usuarios()) {
				throw new ErroHttp(409, "limite_de_usuarios");
			}
			repositorio.atualizar(id, nome, ativo, desativa);
			if (desativa) {
				// Quem sai da equipe não aceita mais um convite que ainda esteja de pé
				convites.descartarTodos(id);
			}
			if (novaGrade != null) {
				repositorio.gravarGrade(id, novaGrade);
			}
		});
		var atual = repositorio.obter(id).orElseThrow(() -> new ErroHttp(404, NAO_ENCONTRADO));
		String perfilAtual = PerfisDaEquipe.perfilDe(permissoes.efetivas(id));
		int responsaveisAtivos = repositorio.responsaveisAtivosAlemDe(id) + (atual.ativo() && PerfisDaEquipe.RESPONSAVEL.equals(perfilAtual) ? 1 : 0);
		return pessoa(atual, convites.pendentes(), perfilAtual, responsaveisAtivos);
	}

	/** Senha temporária nova (troca obrigatória e sessões derrubadas), mostrada só na resposta. A própria senha troca-se por {@code /api/auth/senha}. */
	String novaSenha(Sessao ator, long id) {
		String senha = gerarSenhaTemporaria();
		String hash = SenhaScrypt.gerarHash(senha);
		transacao.executeWithoutResult(status -> {
			repositorio.travarEquipe();
			exigirAutorizado(ator);
			var alvo = repositorio.obter(id).orElseThrow(() -> new ErroHttp(404, NAO_ENCONTRADO));
			if (ator.usuarioId() != null && ator.usuarioId() == alvo.id()) {
				throw new ErroHttp(409, "proprio_responsavel");
			}
			if (!PerfisDaEquipe.cabeEm(permissoes.efetivas(id), doAtor(ator))) {
				throw acimaDoSeu();
			}
			if (convites.pendentes().containsKey(id)) {
				// Quem ainda não aceitou o convite escolhe a senha pelo link: reenvie o convite em vez de gerar uma senha
				throw new ErroHttp(409, "convite_pendente");
			}
			if (!repositorio.redefinirSenha(id, hash)) {
				throw new ErroHttp(404, NAO_ENCONTRADO);
			}
		});
		return senha;
	}

	// --- apoio ---

	private Pessoa pessoa(RepositorioDaEquipeDaClinica.Usuario u, Map<Long, OffsetDateTime> pendentes, String perfil, int responsaveisAtivos) {
		var expira = pendentes.get(u.id());
		// Não se desativa quem já está desativado nem a única pessoa responsável ativa
		boolean podeDesativar = u.ativo() && (!PerfisDaEquipe.RESPONSAVEL.equals(perfil) || responsaveisAtivos > 1);
		return new Pessoa(u.id(), u.nome(), u.login(), perfil, u.ativo(), u.ultimoLoginEm(), expira != null,
				expira == null ? null : expira.toInstant().toString(),
				podeDesativar);
	}

	/** O que o ator tem: o responsável e os outros, pelas permissões gravadas; a equipe da operação ("ver como" em editar), tudo. */
	private Map<String, String> doAtor(Sessao ator) {
		return ator.dono() ? permissoes.doMaster() : permissoes.efetivas(ator.usuarioId());
	}

	/** Dentro do travamento: o ator segue ativo e com cliente_equipe editar (a equipe da operação, que não é usuário, passa). */
	private void exigirAutorizado(Sessao ator) {
		if (ator.dono()) {
			return;
		}
		boolean ativo = repositorio.obter(ator.usuarioId()).map(RepositorioDaEquipeDaClinica.Usuario::ativo).orElse(false);
		if (!ativo || !"editar".equals(permissoes.efetivas(ator.usuarioId()).get("cliente_equipe"))) {
			throw new ErroHttp(403, "cliente_equipe");
		}
	}

	private static ErroHttp acimaDoSeu() {
		return new ErroHttp(403, "perfil_acima_do_seu");
	}

	private static ErroHttp emailJaTemConta() {
		return new ErroHttp(409, "email_ja_tem_conta");
	}

	private static ErroHttp loginJaUsado() {
		return new ErroHttp(409, "Já existe um usuário com esse login");
	}

	/** 16 caracteres de [A-Za-z0-9_-], com pelo menos uma maiúscula (nunca igual a um login, que é minúsculo): a mesma regra da senha provisória dos usuários. */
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
