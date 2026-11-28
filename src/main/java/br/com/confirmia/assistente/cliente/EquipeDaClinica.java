package br.com.confirmia.assistente.cliente;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.limites.LimitesDoCliente;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.seguranca.Sessao;

/**
 * A equipe da clínica (spec P, P4, D16): o responsável convida, muda o perfil, desativa e gera senha nova para os usuários do próprio cliente. As regras que o painel não pode
 * ser a única a guardar ficam aqui: nunca se concede nem se mexe no que está acima do que a pessoa mesma tem, ninguém se desativa nem se rebaixa, o último responsável fica,
 * o limite de usuários ativos vale, e um id de outro cliente não existe (o RLS esconde a linha: 404). A senha temporária nasce aqui, vai uma vez na resposta e nunca
 * para log, auditoria nem banco (só o hash).
 */
@Component
@NoPerfilAtendimento
class EquipeDaClinica {

	private static final String NAO_ENCONTRADO = "Usuário não encontrado";
	private static final SecureRandom ALEATORIO = new SecureRandom();

	/** Uma pessoa da equipe na lista. */
	@JsonPropertyOrder({"id", "nome", "login", "perfil", "ativo", "ultimo_login_em"})
	record Pessoa(long id, String nome, String login, String perfil, boolean ativo, @JsonProperty("ultimo_login_em") @Nullable String ultimoLoginEm) {
	}

	/** O convite: o login e a senha temporária, que só existe nesta resposta. */
	@JsonPropertyOrder({"id", "login", "senha_temporaria"})
	record Convite(long id, String login, @JsonProperty("senha_temporaria") String senhaTemporaria) {

		@Override
		public String toString() {
			return "Convite[id=" + id + "]";
		}
	}

	private final RepositorioDaEquipeDaClinica repositorio;
	private final Permissoes permissoes;
	private final LimitesDoCliente limites;
	private final TransactionTemplate transacao;

	EquipeDaClinica(RepositorioDaEquipeDaClinica repositorio, Permissoes permissoes, LimitesDoCliente limites, TransactionTemplate transacao) {
		this.repositorio = repositorio;
		this.permissoes = permissoes;
		this.limites = limites;
		this.transacao = transacao;
	}

	java.util.List<Pessoa> listar() {
		return repositorio.listar().stream().map(this::pessoa).toList();
	}

	/** Convida: cria o usuário ativo com a grade do perfil e a senha temporária (troca obrigatória). */
	Convite convidar(Sessao ator, String nome, String email, String perfil) {
		var grade = PerfisDaEquipe.grade(perfil);
		String senha = gerarSenhaTemporaria();
		String hash = SenhaScrypt.gerarHash(senha);
		long id = 0;
		try {
			Long criado = transacao.execute(status -> {
				repositorio.travarEquipe();
				// A autorização é conferida já com o cliente travado: uma desativação ou um rebaixamento simultâneo do ator ou do que ele concede já valeu
				exigirAutorizado(ator);
				if (!PerfisDaEquipe.cabeEm(grade, doAtor(ator))) {
					throw acimaDoSeu();
				}
				if (repositorio.loginEmUso(email)) {
					throw loginJaUsado();
				}
				if (repositorio.ativos() >= limites.usuarios()) {
					throw new ErroHttp(409, "limite_de_usuarios");
				}
				return repositorio.criar(email, nome, hash, grade);
			});
			id = criado == null ? 0 : criado;
		}
		catch (org.springframework.dao.DuplicateKeyException loginDeOutro) {
			// Corrida com o gatilho do login único entre as camadas (V10): o login nasceu em outro lado entre a conferência e o INSERT
			throw loginJaUsado();
		}
		if (id == 0) {
			throw loginJaUsado();
		}
		return new Convite(id, email, senha);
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
			if (novaGrade != null) {
				repositorio.gravarGrade(id, novaGrade);
			}
		});
		return pessoa(repositorio.obter(id).orElseThrow(() -> new ErroHttp(404, NAO_ENCONTRADO)));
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
			if (!repositorio.redefinirSenha(id, hash)) {
				throw new ErroHttp(404, NAO_ENCONTRADO);
			}
		});
		return senha;
	}

	// --- apoio ---

	private Pessoa pessoa(RepositorioDaEquipeDaClinica.Usuario u) {
		return new Pessoa(u.id(), u.nome(), u.login(), PerfisDaEquipe.perfilDe(permissoes.efetivas(u.id())), u.ativo(), u.ultimoLoginEm());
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
