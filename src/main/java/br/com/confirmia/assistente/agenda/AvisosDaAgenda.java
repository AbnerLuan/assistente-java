package br.com.confirmia.assistente.agenda;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * Os avisos da agenda à equipe e ao dono (AG7, DG7.8 a DG7.10): o liga/desliga de cada aviso, a hora do resumo da manhã e os telefones do dono que recebem o resumo e os avisos no privado. Sobre a
 * agenda do cliente. Só lê e grava; quem envia é o atendimento. Recusam com {@code agenda_desligada} (as que mexem na configuração) se o portão fecha; {@link #ligado} nunca lança (o aviso
 * que o consulta já aconteceu): sem agenda, liga.
 */
public interface AvisosDaAgenda {

	/** Os avisos que se ligam e desligam, na ordem em que a tela os mostra. */
	List<String> TIPOS = List.of("marcado_ia", "remarcado_ia", "cancelado_ia", "pendente", "espera", "resumo", "sem_confirmacao");
	/** No máximo este tanto de telefones do dono por agenda (DG7.10). */
	int MAXIMO_DE_TELEFONES = 3;
	String RESUMO_HORA_PADRAO = "07:30";

	/** Um telefone do dono (só dígitos, 8 a 20). {@code opera}: pode comandar a agenda pelo privado (spec AGD). */
	record Telefone(long id, String telefone, boolean opera) {
	}

	/** O que a tela edita. */
	record Visao(Map<String, Boolean> avisos, String resumoHora, List<Telefone> telefones, boolean grupoSemPrefixo) {
	}

	Visao ver();

	/** O aviso está ligado? Sem agenda ou com o JSON ilegível, ligado (o padrão). */
	boolean ligado(String tipo);

	/** Grava só o que veio: {@code avisos} troca os tipos citados (tipo desconhecido: {@link ErrosDeValidacao}); {@code resumoHora} {@code HH:MM}. */
	void salvar(@Nullable Map<String, Boolean> avisos, @Nullable String resumoHora);

	/** A hora do resumo da manhã da agenda do cliente. */
	String resumoHora();

	List<Telefone> telefones();

	/** Cadastra (só dígitos, já normalizados). {@code limite_de_telefones} no quarto; {@code telefone_repetido} se já está. */
	Telefone adicionarTelefone(String telefone, @Nullable Long usuarioId);

	/** Toda mensagem de texto ou áudio do grupo da equipe é para o agente (spec AGD, DAGD.3)? Sem agenda, falso. */
	boolean grupoSemPrefixo();

	void definirGrupoSemPrefixo(boolean semPrefixo);

	/** Dá ou tira o poder de comandar a agenda; falso se o id não é da agenda do cliente. */
	boolean definirOpera(long id, boolean opera);

	/** Remove; vazio se o id não é da agenda do cliente. */
	Optional<Telefone> removerTelefone(long id);
}
