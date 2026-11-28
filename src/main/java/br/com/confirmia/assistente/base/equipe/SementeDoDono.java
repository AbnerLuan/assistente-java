package br.com.confirmia.assistente.base.equipe;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

/**
 * A conferência do dono na subida. Desde a spec X a {@code ADMIN_PASSWORD} não existe mais: o dono é o membro {@code dono} da camada da equipe, que já está no banco
 * (criado antes, spec F4, D5), e entra com usuário e senha. A subida nunca falha por causa dele (o webhook e as tarefas não podem parar):
 * <ol>
 * <li>existe {@code dono} ativo: nada a fazer;</li>
 * <li>existe {@code dono} inativo: um {@code ERROR} que aponta a linha de comando de recuperação;</li>
 * <li>não existe {@code dono}: um {@code ERROR} (ninguém entraria no painel como administrador; a criação do dono de uma instalação nova é pendência da spec X).</li>
 * </ol>
 */
@Component
public final class SementeDoDono implements SmartInitializingSingleton {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");

	private final RepositorioDaEquipe equipe;

	SementeDoDono(RepositorioDaEquipe equipe) {
		this.equipe = equipe;
	}

	@Override
	public void afterSingletonsInstantiated() {
		conferir();
	}

	void conferir() {
		Optional<MembroDaEquipe> dono = equipe.dono();
		if (dono.isEmpty()) {
			LOG.error("Não há dono da equipe no banco: ninguém entra no painel como administrador");
		}
		else if (!dono.get().ativo()) {
			LOG.error("O dono da equipe está inativo: ninguém entra no painel como administrador. Reative-o pela linha de comando de recuperação "
					+ "(deploy/vps/equipe.sh <pessoal|atendimento> reativar {})", dono.get().login());
		}
	}
}
