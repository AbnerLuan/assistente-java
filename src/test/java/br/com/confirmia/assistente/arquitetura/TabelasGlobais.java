package br.com.confirmia.assistente.arquitetura;

import java.util.Map;

/**
 * As tabelas de {@code public} sem {@code tenant_id} e fora do RLS por cliente, cada uma com o motivo (spec F2, D5). Tabela nova do schema ou tem
 * {@code tenant_id} e a política {@code isolamento_por_cliente}, ou entra aqui com o motivo (e uma decisão); o {@link CatalogoDoIsolamentoTest}
 * cobra.
 */
final class TabelasGlobais {

	static final Map<String, String> MOTIVOS = Map.of(
			"flyway_schema_history", "do dono do schema; a aplicação não acessa (V2)",
			"parceiro", "cadastro da plataforma; a aplicação não tem nenhum acesso na F2 (V4)",
			"meta", "só o batimento do processo (RepositorioDePedidos.CHAVE_VIVO): estado do processo, não de cliente",
			"log_servidor", "log do servidor, gravado pelo GravadorDeLogs com conexão própria e sem contexto; é da operação (D11)",
			"painel_passe_usado", "só jti aleatório e instante, anti-repetição, sem dado de negócio",
			"cliente", "é o próprio cliente: sem tenant_id, RLS por id = app_cliente_atual() e só SELECT para a aplicação");

	private TabelasGlobais() {
	}
}
