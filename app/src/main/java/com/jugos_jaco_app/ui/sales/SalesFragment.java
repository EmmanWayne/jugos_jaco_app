package com.jugos_jaco_app.ui.sales;

import android.app.Dialog;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ArrayAdapter;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.NavDestination;
import androidx.navigation.Navigation;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.android.volley.DefaultRetryPolicy;
import com.android.volley.NetworkResponse;
import com.android.volley.Request;
import com.android.volley.toolbox.JsonObjectRequest;
import com.android.volley.toolbox.Volley;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.snackbar.Snackbar;
import com.jugos_jaco_app.R;
import com.jugos_jaco_app.databinding.FragmentSalesBinding;
import com.jugos_jaco_app.ui.adapters.SalesAdapter;
import com.jugos_jaco_app.ui.clients.ClientsFragment;
import com.jugos_jaco_app.ui.models.Client;
import com.jugos_jaco_app.ui.models.Sale;
import com.jugos_jaco_app.ui.payments.PaymentsFragment;
import com.jugos_jaco_app.ui.utilities.DateFormats;
import com.jugos_jaco_app.ui.utilities.MoneyFormat;
import com.jugos_jaco_app.ui.utilities.Utilities;
import com.jugos_jaco_app.ui.utilities.VolleySingleton;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Fragment para mostrar la lista de ventas.
 */
public class SalesFragment extends Fragment implements SalesAdapter.OnSaleClickListener {

    private FragmentSalesBinding binding;
    private SaleViewModel saleViewModel;
    private SalesAdapter salesAdapter;
    
    // Variables para almacenar los totales
    private double currentCashSales = 0.0;
    private double currentCreditSales = 0.0;
    private double currentTotalPayments = 0.0;

    // Estado de ventas y abonos: mientras cargan o si fallan no se muestran montos
    // (ni totales calculados) que no correspondan a la fecha seleccionada.
    private static final String TAG = "SalesFragment";
    private static final String NO_VALUE = "—";
    private static final String STATE_SALES_DATE = "sales_date";
    private static final String STATE_PAYMENTS_DATE = "payments_date";
    private static final String PAYMENTS_REQUEST_TAG = "SalesFragment.payments";
    private static final int PAYMENTS_TIMEOUT_MS = 10000;
    private boolean salesPending = false;
    private boolean salesLoadFailed = false;
    private boolean paymentsPending = false;
    private boolean paymentsLoadFailed = false;
    private int paymentsRequestSequence = 0;
    /**
     * Fechas seleccionadas. Sobreviven al volver de otra pantalla (el fragment sigue en
     * el back stack) y se guardan en onSaveInstanceState. Ventas: dd-MM-yyyy o null (hoy).
     * Abonos: yyyy-MM-dd; se pasa a la vista de abonos.
     */
    private String selectedSalesDate;
    private String selectedPaymentsDate;
    private Snackbar paymentsErrorSnackbar;
    
    // Vistas
    private RecyclerView rvSales;
    private TextView tvCashSales, tvCreditSales, tvTotalSales, tvNoSales, tvTotalPayments, tvTotalExpected;
    private ProgressBar progressBar;
    private ExtendedFloatingActionButton fabNewSale;
    private EditText etSearchClient;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             ViewGroup container, Bundle savedInstanceState) {
        // Inicializar ViewModel
        saleViewModel = new ViewModelProvider(this).get(SaleViewModel.class);

        // Habilitar menú de opciones para el calendario
        setHasOptionsMenu(true);

        // Inflar layout
        binding = FragmentSalesBinding.inflate(inflater, container, false);
        View root = binding.getRoot();

        // Inicializar vistas
        initializeViews(root);
        setupRecyclerView();
        setupObservers();
        setupListeners();
        
        // Restaurar la fecha elegida si el proceso se recreó
        if (savedInstanceState != null && selectedPaymentsDate == null) {
            selectedSalesDate = savedInstanceState.getString(STATE_SALES_DATE);
            selectedPaymentsDate = savedInstanceState.getString(STATE_PAYMENTS_DATE);
        }

        // Cargar la fecha que eligió el usuario; si no eligió ninguna, "hoy" se calcula de
        // nuevo (al volver después de medianoche, ventas y abonos son del mismo día nuevo).
        boolean userPickedDate = selectedSalesDate != null;
        loadSales(selectedSalesDate, userPickedDate ? selectedPaymentsDate : null);

        return root;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_SALES_DATE, selectedSalesDate);
        outState.putString(STATE_PAYMENTS_DATE, selectedPaymentsDate);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull android.view.MenuItem item) {
        if (item.getItemId() == R.id.action_select_day) {
            showDatePicker();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void showDatePicker() {
        // Abre en la fecha que se está mostrando (hoy si no se eligió otra)
        java.util.Calendar today = java.util.Calendar.getInstance();
        if (selectedPaymentsDate != null && DateFormats.isValidApiDate(selectedPaymentsDate)) {
            String[] parts = selectedPaymentsDate.split("-");
            today.set(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]) - 1, Integer.parseInt(parts[2]));
        }
        android.app.DatePickerDialog datePickerDialog = new android.app.DatePickerDialog(
                requireContext(),
                (view, year, month, dayOfMonth) -> {
                    // Formato para ventas: dd-MM-yyyy. Locale.US garantiza dígitos ASCII;
                    // no afecta el día elegido (el locale no cambia la zona horaria).
                    String salesDate = String.format(Locale.US, "%02d-%02d-%04d", dayOfMonth, month + 1, year);
                    // Formato para pagos: yyyy-MM-dd
                    String paymentsDate = DateFormats.toApiDate(year, month, dayOfMonth);
                    
                    loadSales(salesDate, paymentsDate);
                },
                today.get(java.util.Calendar.YEAR),
                today.get(java.util.Calendar.MONTH),
                today.get(java.util.Calendar.DAY_OF_MONTH)
        );
        datePickerDialog.getDatePicker().setCalendarViewShown(true);
        // Sin fechas futuras: no hay ventas ni abonos que mostrar
        datePickerDialog.getDatePicker().setMaxDate(System.currentTimeMillis());
        datePickerDialog.show();
    }

    /**
     * Inicializa las vistas del fragment.
     */
    private void initializeViews(View view) {
        rvSales = view.findViewById(R.id.rvSales);
        tvCashSales = view.findViewById(R.id.tvCashSales);
        tvCreditSales = view.findViewById(R.id.tvCreditSales);
        tvTotalSales = view.findViewById(R.id.tvTotalSales);
        tvTotalPayments = view.findViewById(R.id.tvTotalPayments);
        tvTotalExpected = view.findViewById(R.id.tvTotalExpected);
        tvNoSales = view.findViewById(R.id.tvNoSales);
        progressBar = view.findViewById(R.id.progressBar);
        fabNewSale = view.findViewById(R.id.fabNewSale);
        etSearchClient = view.findViewById(R.id.etSearchClient);
    }

    /**
     * Configura el RecyclerView para mostrar las ventas.
     */
    private void setupRecyclerView() {
        salesAdapter = new SalesAdapter(new ArrayList<>(), this);
        rvSales.setLayoutManager(new LinearLayoutManager(getContext()));
        rvSales.setAdapter(salesAdapter);
    }

    /**
     * Configura los observadores para los LiveData del ViewModel.
     */
    private void setupObservers() {
        // Observar lista de ventas
        saleViewModel.getSalesList().observe(getViewLifecycleOwner(), sales -> {
            salesAdapter.updateSales(sales);
            
            // Mostrar mensaje si no hay ventas
            if (sales.isEmpty()) {
                tvNoSales.setVisibility(View.VISIBLE);
                rvSales.setVisibility(View.GONE);
            } else {
                tvNoSales.setVisibility(View.GONE);
                rvSales.setVisibility(View.VISIBLE);
            }
        });

        // Observar estado de carga
        saleViewModel.getIsLoading().observe(getViewLifecycleOwner(), isLoading -> {
            progressBar.setVisibility(isLoading ? View.VISIBLE : View.GONE);

            // Terminó la carga de ventas pedida: éxito o error según el mensaje del ViewModel
            if (!isLoading && salesPending) {
                salesPending = false;
                String error = saleViewModel.getErrorMessage().getValue();
                salesLoadFailed = error != null && !error.isEmpty();
                renderSalesCards();
                updateCalculatedTotals();
            }
        });

        // Observar mensajes de error
        saleViewModel.getErrorMessage().observe(getViewLifecycleOwner(), errorMsg -> {
            if (errorMsg != null && !errorMsg.isEmpty()) {
                Toast.makeText(getContext(), errorMsg, Toast.LENGTH_LONG).show();
            }
        });

        // Observar totales
        saleViewModel.getCashSalesTotal().observe(getViewLifecycleOwner(), total -> {
            currentCashSales = total;
            renderSalesCards();
            updateCalculatedTotals();
        });

        saleViewModel.getCreditSalesTotal().observe(getViewLifecycleOwner(), total -> {
            currentCreditSales = total;
            renderSalesCards();
            updateCalculatedTotals();
        });

        saleViewModel.getTotalSales().observe(getViewLifecycleOwner(), total -> {
            // El total acumulado ahora incluye abonos, se calcula en updateCalculatedTotals()
        });
    }

    /**
     * Configura los listeners para los componentes interactivos.
     */
    private void setupListeners() {
        // Listener para el botón de nueva venta
        fabNewSale.setOnClickListener(v -> {
            showClientSelectionDialog();
        });

        // Tocar la tarjeta de abonos abre el detalle con la misma fecha
        binding.layoutTotalPayments.setOnClickListener(v -> openPaymentsDetail());
        
        // Listener para el campo de búsqueda
        etSearchClient.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                // No se necesita implementación
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                // Filtrar la lista de ventas por nombre de cliente
                if (salesAdapter != null) {
                    salesAdapter.getFilter().filter(s.toString());
                }
            }

            @Override
            public void afterTextChanged(Editable s) {
                // No se necesita implementación
            }
        });
    }

    /**
     * Carga las ventas desde el servidor para una fecha específica.
     */
    private void loadSales(String salesDate, String paymentsDate) {
        if (getContext() != null) {
            selectedSalesDate = salesDate;
            selectedPaymentsDate = paymentsDate != null ? paymentsDate : DateFormats.todayApiDate();
            renderSummaryTitle();

            // Hasta que respondan, no se muestran los montos de la fecha anterior
            salesPending = true;
            salesLoadFailed = false;
            renderSalesCards();

            saleViewModel.loadSales(getContext(), salesDate);
            loadTodayPayments(selectedPaymentsDate); // Cargar también los pagos de la fecha seleccionada
        }
    }

    /** El título indica la fecha cuando no es hoy (la fecha elegida no se ve en otro lugar). */
    private void renderSummaryTitle() {
        boolean isToday = DateFormats.todayApiDate().equals(selectedPaymentsDate);
        binding.tvSalesSummaryTitle.setText(isToday
                ? "Resumen de Ventas"
                : "Resumen de Ventas · " + DateFormats.apiToDisplay(selectedPaymentsDate));
    }

    private void renderSalesCards() {
        boolean unavailable = salesPending || salesLoadFailed;
        tvCashSales.setText(unavailable ? NO_VALUE : MoneyFormat.lempiras(currentCashSales));
        tvCreditSales.setText(unavailable ? NO_VALUE : MoneyFormat.lempiras(currentCreditSales));
    }

    /** Monto de la tarjeta de abonos; TalkBack lee la descripción del contenedor clickeable. */
    private void setPaymentsCardText(String text) {
        tvTotalPayments.setText(text);
        String spoken = NO_VALUE.equals(text) ? "no disponible" : text;
        binding.layoutTotalPayments.setContentDescription(
                "Abonos del día: " + spoken + ". Toca para ver el detalle.");
    }

    /**
     * Carga los pagos de la fecha seleccionada (o actual) desde el servidor.
     */
    private void loadTodayPayments(String date) {
        if (binding == null) {
            return;
        }
        // yyyy-MM-dd con dígitos ASCII y el día local del dispositivo
        final String queryDate = date != null ? date : DateFormats.todayApiDate();
        final int sequence = ++paymentsRequestSequence;
        dismissPaymentsError();

        // Mientras carga no se muestra el total de la fecha anterior
        paymentsPending = true;
        paymentsLoadFailed = false;
        setPaymentsCardText(NO_VALUE);
        updateCalculatedTotals();

        String url = Utilities.URL + "account-receivable/payments?date=" + queryDate;
        // Se lee aquí: getHeaders() corre más tarde, cuando el fragment ya podría no existir.
        final String authorization = ClientsFragment.getAuthorizationHeader(requireContext());

        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.GET,
                url,
                null,
                response -> {
                    // Ignorar respuestas viejas (otra fecha) o de una vista ya destruida
                    if (binding == null || sequence != paymentsRequestSequence) {
                        return;
                    }
                    try {
                        JSONArray dataArray = response.getJSONArray("data");
                        double totalPayments = 0.0;

                        // Sumar todos los pagos del día
                        for (int i = 0; i < dataArray.length(); i++) {
                            JSONObject payment = dataArray.getJSONObject(i);
                            totalPayments += payment.getDouble("amount");
                        }

                        paymentsPending = false;
                        paymentsLoadFailed = false;
                        currentTotalPayments = totalPayments;
                        setPaymentsCardText(MoneyFormat.lempiras(totalPayments));
                        updateCalculatedTotals();
                    } catch (JSONException e) {
                        // Sin el mensaje de la excepción: org.json lo arma con el valor recibido.
                        Log.e(TAG, "Respuesta de abonos inválida (" + queryDate + "): "
                                + e.getClass().getSimpleName());
                        onPaymentsLoadFailed();
                    }
                },
                error -> {
                    if (binding == null || sequence != paymentsRequestSequence) {
                        return;
                    }
                    NetworkResponse networkResponse = error.networkResponse;
                    Log.w(TAG, "Error al cargar abonos (" + queryDate + ", status "
                            + (networkResponse != null ? networkResponse.statusCode : -1) + ")", error);
                    onPaymentsLoadFailed();
                }
        ) {
            @Override
            public Map<String, String> getHeaders() {
                Map<String, String> headers = new HashMap<>();
                headers.put("Authorization", authorization);
                headers.put("Accept", "application/json");
                return headers;
            }
        };

        // GET idempotente: un reintento con timeout amplio para redes móviles lentas.
        request.setRetryPolicy(new DefaultRetryPolicy(PAYMENTS_TIMEOUT_MS, 1, 1f));
        request.setTag(PAYMENTS_REQUEST_TAG);

        // Cola compartida (no una cola nueva por petición); se cancela en onDestroyView
        VolleySingleton.getInstance(requireContext()).addToRequestQueue(request);
    }

    /**
     * La carga de abonos falló: no se muestra un total falso (L. 0.00), los totales que
     * dependen de los abonos quedan en "—" y se ofrece reintentar.
     */
    private void onPaymentsLoadFailed() {
        paymentsPending = false;
        paymentsLoadFailed = true;
        currentTotalPayments = 0.0;
        setPaymentsCardText(NO_VALUE);
        updateCalculatedTotals();

        paymentsErrorSnackbar = Snackbar.make(binding.getRoot(),
                "No se pudieron cargar los abonos.", Snackbar.LENGTH_INDEFINITE);
        paymentsErrorSnackbar.setAction("Reintentar", v -> loadTodayPayments(selectedPaymentsDate));
        paymentsErrorSnackbar.setAnchorView(fabNewSale); // que no tape el botón de nueva venta
        paymentsErrorSnackbar.show();
    }

    private void dismissPaymentsError() {
        if (paymentsErrorSnackbar != null) {
            paymentsErrorSnackbar.dismiss();
            paymentsErrorSnackbar = null;
        }
    }

    /**
     * Abre la vista de abonos con la fecha que se está mostrando en Ventas.
     */
    private void openPaymentsDetail() {
        // Un doble toque dispararía dos navegaciones; la segunda ya no encuentra la acción
        // desde PaymentsFragment y lanza IllegalArgumentException. Solo se navega desde Ventas.
        NavController navController = Navigation.findNavController(requireView());
        NavDestination current = navController.getCurrentDestination();
        if (current == null || current.getId() != R.id.nav_ventas) {
            return;
        }

        String date = selectedPaymentsDate != null ? selectedPaymentsDate : DateFormats.todayApiDate();
        Bundle bundle = new Bundle();
        bundle.putString(PaymentsFragment.ARG_START_DATE, date);
        bundle.putString(PaymentsFragment.ARG_END_DATE, date);
        navController.navigate(R.id.action_nav_ventas_to_paymentsFragment, bundle);
    }

    /**
     * Actualiza los totales calculados (Total Esperado y Total Acumulado).
     */
    private void updateCalculatedTotals() {
        // Sin ventas y abonos confiables de la fecha seleccionada no se pueden calcular
        if (salesPending || salesLoadFailed || paymentsPending || paymentsLoadFailed) {
            tvTotalExpected.setText(NO_VALUE);
            tvTotalSales.setText(NO_VALUE);
            return;
        }

        // Total Esperado = Ventas al Contado + Abonos del Día
        double totalExpected = currentCashSales + currentTotalPayments;
        tvTotalExpected.setText(MoneyFormat.lempiras(totalExpected));
        
        // Total Acumulado = Ventas al Contado + Ventas al Crédito + Abonos del Día
        double totalAccumulated = currentCashSales + currentCreditSales + currentTotalPayments;
        tvTotalSales.setText(MoneyFormat.lempiras(totalAccumulated));
    }

    /**
     * Maneja el clic en una venta.
     */
    @Override
    public void onSaleClick(Sale sale) {
        // Navegar al fragmento de detalles de venta
        Bundle bundle = new Bundle();
        bundle.putSerializable("sale", sale);
        Navigation.findNavController(getView()).navigate(R.id.action_nav_ventas_to_saleDetailFragment, bundle);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        dismissPaymentsError();
        VolleySingleton.getInstance(requireContext()).getRequestQueue().cancelAll(PAYMENTS_REQUEST_TAG);
        binding = null;
    }
    
    /**
     * Actualiza el adaptador con la lista filtrada de clientes
     * @param adapter El adaptador a actualizar
     * @param clientList La lista de clientes filtrada
     */
    private void updateClientAdapter(ArrayAdapter<String> adapter, List<Client> clientList) {
        adapter.clear();
        for (Client client : clientList) {
            String displayName = client.getFirstName() + " " + client.getLastName();
            if (client.getBusinessName() != null && !client.getBusinessName().isEmpty()) {
                displayName += " - " + client.getBusinessName();
            }
            adapter.add(displayName);
        }
        adapter.notifyDataSetChanged();
    }
    
    /**
     * Muestra un diálogo para seleccionar un cliente antes de crear una nueva venta
     * con un campo de búsqueda para filtrar la lista de clientes
     */
    private void showClientSelectionDialog() {
        // Mostrar un diálogo de progreso mientras se cargan los clientes
        AlertDialog progressDialog = new AlertDialog.Builder(requireContext())
                .setMessage("Cargando clientes...")
                .setCancelable(false)
                .create();
        progressDialog.show();
        
        // Cargar la lista de clientes desde el servidor
        String url = Utilities.URL + "clients";
        
        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.GET,
                url,
                null,
                response -> {
                    progressDialog.dismiss();
                    try {
                        List<Client> clientList = new ArrayList<>();
                        List<Client> filteredClientList = new ArrayList<>();
                        JSONArray clientsJson = response.getJSONArray("data");
                        
                        for (int i = 0; i < clientsJson.length(); i++) {
                            org.json.JSONObject clientJson = clientsJson.getJSONObject(i);
                            String id = String.valueOf(clientJson.getInt("id"));
                            String firstName = clientJson.getString("first_name");
                            String lastName = clientJson.getString("last_name");
                            String businessName = clientJson.getString("business_name");
                            
                            // Crear un objeto Client con los datos mínimos necesarios
                            Client client = new Client(
                                    id, firstName, lastName, "", "", "", "", "", "", "", "", "",
                                    businessName, "", "", "", 0, 0.0
                            );
                            clientList.add(client);
                            filteredClientList.add(client);
                        }
                        
                        // Crear un layout personalizado para el diálogo con un campo de búsqueda
                        View dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_client_search, null);
                        EditText searchEditText = dialogView.findViewById(R.id.etSearchClient);
                        ListView clientListView = dialogView.findViewById(R.id.lvClients);
                        
                        // Crear un adaptador para la lista de clientes
                        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(), 
                                android.R.layout.simple_list_item_1);
                        clientListView.setAdapter(adapter);
                        
                        // Actualizar el adaptador con la lista de clientes
                        updateClientAdapter(adapter, filteredClientList);
                        
                        // Configurar el listener para el campo de búsqueda
                        searchEditText.addTextChangedListener(new TextWatcher() {
                            @Override
                            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                                // No se necesita implementación
                            }
                            
                            @Override
                            public void onTextChanged(CharSequence s, int start, int before, int count) {
                                // Filtrar la lista de clientes según el texto de búsqueda
                                String searchText = s.toString().toLowerCase();
                                filteredClientList.clear();
                                
                                for (Client client : clientList) {
                                    String fullName = client.getFirstName().toLowerCase() + " " + client.getLastName().toLowerCase();
                                    String business = client.getBusinessName() != null ? client.getBusinessName().toLowerCase() : "";
                                    
                                    if (fullName.contains(searchText) || business.contains(searchText)) {
                                        filteredClientList.add(client);
                                    }
                                }
                                
                                // Actualizar el adaptador con la lista filtrada
                                updateClientAdapter(adapter, filteredClientList);
                            }
                            
                            @Override
                            public void afterTextChanged(Editable s) {
                                // No se necesita implementación
                            }
                        });
                        
                        // Crear el diálogo con el layout personalizado
                        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                                .setTitle("Seleccionar Cliente")
                                .setView(dialogView)
                                .setNegativeButton("Cancelar", (dialogInterface, which) -> dialogInterface.dismiss())
                                .create();
                        
                        // Configurar el listener para la selección de un cliente
                        clientListView.setOnItemClickListener((parent, view, position, id) -> {
                            Client selectedClient = filteredClientList.get(position);
                            // Navegar a NewSaleFragment con el cliente seleccionado
                            Bundle bundle = new Bundle();
                            bundle.putString("clientId", selectedClient.getId());
                            bundle.putString("clientName", selectedClient.getFirstName() + " " + selectedClient.getLastName());
                            // Cerrar el diálogo antes de navegar
                            dialog.dismiss();
                            Navigation.findNavController(getView()).navigate(R.id.action_nav_ventas_to_newSaleFragment, bundle);
                        });
                        
                        // Mostrar el diálogo
                        dialog.show();
                        
                    } catch (JSONException e) {
                        Toast.makeText(requireContext(), "Error al procesar los datos de clientes", Toast.LENGTH_SHORT).show();
                    }
                },
                error -> {
                    progressDialog.dismiss();
                    Toast.makeText(requireContext(), "Error al cargar los clientes", Toast.LENGTH_SHORT).show();
                }
        ) {
            @Override
            public Map<String, String> getHeaders() {
                Map<String, String> headers = new HashMap<>();
                headers.put("Authorization", ClientsFragment.getAuthorizationHeader(requireContext()));
                headers.put("Accept", "application/json");
                return headers;
            }
        };
        
        Volley.newRequestQueue(requireContext()).add(request);
    }
}