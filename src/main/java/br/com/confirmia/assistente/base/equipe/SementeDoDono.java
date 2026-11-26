package br.com.confirmia.assistente.base.equipe;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.Segredos;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * O dono nasce da {@code ADMIN_PASSWORD} na primeira subida (spec F4, D5), antes de a aplicação aceitar pedidos: a variável só cria o membro {@code dono} da camada da
 * equipe e nunca redefine a senha dele (depois disso a senha vive no banco, no hash do membro). As cinco situações:
 * <ol>
 * <li>já existe {@code dono} ativo: nada a criar; se a variável ainda está no ambiente, um {@code WARN} por subida;</li>
 * <li>não existe {@code dono} e há senha: cria (login {@code assistente.equipe.login-do-dono}, padrão {@code dono}, sem trocar a senha);</li>
 * <li>não existe {@code dono} e não há senha: a subida falha (sem dono e sem como criá-lo, ninguém entraria no painel);</li>
 * <li>existe {@code dono} inativo: a aplicação sobe (o webhook e as tarefas não podem parar) e loga um {@code ERROR} que aponta a linha de comando;</li>
 * <li>o login do dono colide com um usuário do painel: a subida falha.</li>
 * </ol>
 * Nenhuma mensagem leva a senha nem o hash.
 */
@Component
public final class SementeDoDono implements SmartInitializingSingleton {

	public static final String CHAVE_DO_LOGIN = "assistente.equipe.login-do-dono";
	static final String NOME_DO_DONO = "Administrador";
	private static final Pattern LOGIN_VALIDO = Pattern.compile("[a-z0-9._@-]{3,60}");
	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	/** Logger do aviso da {@code ADMIN_PASSWORD}: um nome próprio para o profile de teste o calar (todo contexto de teste sobe com o dono já no banco e a variável definida). */
	static final Logger AVISO = LoggerFactory.getLogger("assistente.equipe.aviso");

	private final RepositorioDaEquipe equipe;
	private final Segredos segredos;
	private final Environment ambiente;

	SementeDoDono(RepositorioDaEquipe equipe, Segredos segredos, Environment ambiente) {
		this.equipe = equipe;
		this.segredos = segredos;
		this.ambiente = ambiente;
	}

	@Override
	public void afterSingletonsInstantiated() {
		semear();
	}

	void semear() {
		String senha = segredos.adminPassword();
		boolean temSenha = senha != null && !PythonTexto.strip(senha).isEmpty();
		Optional<MembroDaEquipe> dono = equipe.dono();
		if (dono.isPresent()) {
			if (!dono.get().ativo()) {
				LOG.error("O dono da equipe está inativo: ninguém entra no painel como administrador. Reative-o pela linha de comando de recuperação "
						+ "(deploy/vps/equipe.sh <pessoal|atendimento> reativar {})", dono.get().login());
			}
			if (temSenha) {
				AVISO.warn(
						"A ADMIN_PASSWORD não é mais usada: o dono está no banco; tire-a do .env depois da janela de volta (deploy/vps/README.md, \"A camada da equipe\")");
			}
			return;
		}
		if (!temSenha) {
			throw new IllegalStateException(
					"Não há dono da equipe no banco e a ADMIN_PASSWORD não está definida: sem ela não há como criá-lo e ninguém entraria no painel");
		}
		String login = ambiente.getProperty(CHAVE_DO_LOGIN, "dono").strip().toLowerCase(Locale.ROOT);
		if (!LOGIN_VALIDO.matcher(login).matches() || login.equals("master")) {
			throw new IllegalStateException(CHAVE_DO_LOGIN + " inválido: de 3 a 60 caracteres (letras sem acento, dígitos e . _ @ -), e não pode ser 'master'");
		}
		boolean criou;
		try {
			criou = equipe.criarDono(login, NOME_DO_DONO, SenhaScrypt.gerarHash(senha));
		}
		catch (DataIntegrityViolationException colisao) {
			throw new IllegalStateException(
					"O login do dono (" + CHAVE_DO_LOGIN + " = " + login + ") já é de um usuário do painel: configure outro login para o dono");
		}
		if (criou) {
			LOG.info("Dono da equipe criado a partir da ADMIN_PASSWORD (login {})", login);
		}
		else if (equipe.dono().isEmpty()) {
			// ON CONFLICT DO NOTHING sem dono criado: o login é de outro membro da equipe
			throw new IllegalStateException(
					"O login do dono (" + CHAVE_DO_LOGIN + " = " + login + ") já é de outro membro da equipe: configure outro login para o dono");
		}
	}
}
