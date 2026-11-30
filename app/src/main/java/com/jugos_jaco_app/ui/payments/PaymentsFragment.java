package com.jugos_jaco_app.ui.payments;

import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Pair;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.android.volley.DefaultRetryPolicy;
import com.android.volley.NetworkResponse;
import com.android.volley.Request;
import com.android.volley.VolleyError;
import com.android.volley.toolbox.JsonObjectRequest;
import com.google.android.material.datepicker.CalendarConstraints;
import com.google.android.material.datepicker.DateValidatorPointBackward;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.snackbar.Snackbar;
import com.jugos_jaco_app.MainActivity;
import com.jugos_jaco_app.databinding.FragmentPaymentsBinding;
import com.jugos_jaco_app.ui.adapters.SellerPaymentAdapter;
import com.jugos_jaco_app.ui.clients.ClientsFragment;
import com.jugos_jaco_app.ui.models.Payment;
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
import java.util.concurrent.TimeUnit;

/**
 * Abonos del vendedor en un rango de fechas (GET account-receivable/payments).
 * Recibe opcionalmente {@link #ARG_START_DATE} y {@link #ARG_END_DATE} (yyyy-MM-dd);
 * sin argumentos muestra los abonos de hoy.
 */
public class PaymentsFragment extends Fragment {

    public static final String ARG_START_DATE = "start_date";
    public static final String ARG_END_DATE = "end_date";

    /** Mismo límite que valida la API. */
    private static final int MAX_RANGE_DAYS = 31;
    private static final String TAG = "PaymentsFragment";
    private static final String RANGE_PICKER_TAG = "payments_range_picker";
    /** Etiqueta de las peticiones de esta pantalla, para cancelarlas al salir. */
    private static final String REQUEST_TAG = "PaymentsFragment.payments";
    private static final int TIMEOUT_MS = 10000;

    private FragmentPaymentsBinding binding;
    private SellerPaymentAdapter adapter;
    private String startDate;
    private String endDate;
    /** La última carga respondió 401: el botón del estado de error lleva al login. */
    private boolean sessionExpired = false;

    /** Solo se aplica la respuesta de la última petición (descarta respuestas viejas). */
    private int requestSequence = 0;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        binding = FragmentPaymentsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        restoreRange(savedInstanceState);

        adapter = new SellerPaymentAdapter();
        binding.rvPayments.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvPayments.setAdapter(adapter);

        binding.btnSelectRange.setOnClickListener(v -> showRangePicker(startDate, endDate));
        binding.btnRetry.setOnClickListener(v -> onErrorActionClicked());

        // Tras una rotación el selector se restaura solo, pero sin listener: se vuelve a enlazar.
        reattachRangePickerListener();

        renderDateRange();
        loadPayments();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(ARG_START_DATE, startDate);
        outState.putString(ARG_END_DATE, endDate);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        VolleySingleton.getInstance(requireContext()).getRequestQueue().cancelAll(REQUEST_TAG);
        binding = null;
    }

    /** Toma el rango del estado guardado o de los argumentos; si no es válido usa hoy. */
    private void restoreRange(@Nullable Bundle savedInstanceState) {
        Bundle source = savedInstanceState != null ? savedInstanceState : getArguments();
        String today = DateFormats.todayApiDate();
        String start = source != null ? source.getString(ARG_START_DATE) : null;
        String end = source != null ? source.getString(ARG_END_DATE) : null;

        if (!DateFormats.isValidApiDate(start)) {
            start = today;
        }
        if (!DateFormats.isValidApiDate(end)) {
            end = start;
        }
        if (DateFormats.daysBetweenInclusive(start, end) < 1
                || DateFormats.daysBetweenInclusive(start, end) > MAX_RANGE_DAYS) {
            end = start;
        }
        startDate = start;
        endDate = end;
    }

    private void showRangePicker(String selectedStart, String selectedEnd) {
        // El picker trabaja con medianoche UTC; "hoy" se calcula con la zona del
        // dispositivo y se convierte, para no habilitar mañana en la noche local.
        long todaySelection = DateFormats.toPickerSelection(DateFormats.todayApiDate());
        CalendarConstraints constraints = new CalendarConstraints.Builder()
                .setEnd(todaySelection)
                .setValidator(DateValidatorPointBackward.before(todaySelection))
                .build();

        MaterialDatePicker<Pair<Long, Long>> picker = MaterialDatePicker.Builder.dateRangePicker()
                .setTitleText("Rango de fechas (máximo " + MAX_RANGE_DAYS + " días)")
                .setSelection(new Pair<>(
                        DateFormats.toPickerSelection(selectedStart),
                        DateFormats.toPickerSelection(selectedEnd)))
                .setCalendarConstraints(constraints)
                .build();

        attachRangePickerListener(picker);
        picker.show(getChildFragmentManager(), RANGE_PICKER_TAG);
    }

    @SuppressWarnings("unchecked")
    private void reattachRangePickerListener() {
        Fragment restored = getChildFragmentManager().findFragmentByTag(RANGE_PICKER_TAG);
        if (restored instanceof MaterialDatePicker) {
            attachRangePickerListener((MaterialDatePicker<Pair<Long, Long>>) restored);
        }
    }

    private void attachRangePickerListener(MaterialDatePicker<Pair<Long, Long>> picker) {
        picker.clearOnPositiveButtonClickListeners();
        picker.addOnPositiveButtonClickListener(selection -> {
            if (binding == null || selection == null || selection.first == null || selection.second == null) {
                return;
            }
            String newStart = DateFormats.fromPickerSelection(selection.first);
            String newEnd = DateFormats.fromPickerSelection(selection.second);

            if (DateFormats.daysBetweenInclusive(newStart, newEnd) > MAX_RANGE_DAYS) {
                // Se reabre conservando la fecha inicial y con la final ajustada al máximo,
                // para que el usuario no pierda lo que eligió.
                String maxEnd = DateFormats.fromPickerSelection(
                        selection.first + TimeUnit.DAYS.toMillis(MAX_RANGE_DAYS - 1));
                Snackbar.make(binding.getRoot(),
                        "El rango no puede superar " + MAX_RANGE_DAYS + " días. Ajusta la fecha final.",
                        Snackbar.LENGTH_LONG).show();
                showRangePicker(newStart, maxEnd);
                return;
            }

            startDate = newStart;
            endDate = newEnd;
            renderDateRange();
            loadPayments();
        });
    }

    private void onErrorActionClicked() {
        if (sessionExpired && getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).clearSessionAndRedirectToLogin();
            return;
        }
        loadPayments();
    }

    private void loadPayments() {
        if (binding == null) {
            return;
        }
        final int sequence = ++requestSequence;
        final String rangeForLog = startDate + ".." + endDate;
        showLoading();

        String url = Utilities.URL + "account-receivable/payments?start_date=" + startDate
                + "&end_date=" + endDate;
        // Se lee aquí: getHeaders() corre más tarde, cuando el fragment ya podría no existir.
        final String authorization = ClientsFragment.getAuthorizationHeader(requireContext());

        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.GET,
                url,
                null,
                response -> {
                    if (binding == null || sequence != requestSequence) {
                        return;
                    }
                    try {
                        showPayments(parsePayments(response.getJSONArray("data")));
                    } catch (JSONException e) {
                        // Sin el mensaje de la excepción: org.json lo arma con el valor recibido.
                        Log.e(TAG, "Respuesta de abonos inválida (" + rangeForLog + "): "
                                + e.getClass().getSimpleName());
                        showError("No se pudo leer la respuesta del servidor.", false);
                    }
                },
                error -> {
                    if (binding == null || sequence != requestSequence) {
                        return;
                    }
                    Log.w(TAG, "Error al cargar abonos (" + rangeForLog + ", status "
                            + statusCodeOf(error) + ")", error);
                    showError(messageFor(error), statusCodeOf(error) == 401);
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
        request.setRetryPolicy(new DefaultRetryPolicy(TIMEOUT_MS, 1, 1f));
        request.setTag(REQUEST_TAG);

        VolleySingleton.getInstance(requireContext()).addToRequestQueue(request);
    }

    private static List<Payment> parsePayments(JSONArray data) throws JSONException {
        List<Payment> payments = new ArrayList<>();
        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.getJSONObject(i);
            Payment payment = new Payment(
                    item.getInt("id"),
                    item.getDouble("amount"),
                    item.optDouble("balance_after_payment", 0),
                    item.optString("payment_date"),
                    nullableString(item, "payment_method"));
            payment.setAccountReceivableId(item.isNull("account_receivable_id")
                    ? null : item.optInt("account_receivable_id"));
            payment.setAccountReceivableName(nullableString(item, "account_receivable_name"));
            payment.setClientName(nullableString(item, "client_name"));
            payment.setBusinessName(nullableString(item, "business_name"));
            payments.add(payment);
        }
        return payments;
    }

    /** optString devuelve "null" para un null de JSON; aquí se devuelve null de verdad. */
    @Nullable
    private static String nullableString(JSONObject item, String key) {
        return item.isNull(key) ? null : item.optString(key);
    }

    private static int statusCodeOf(VolleyError error) {
        NetworkResponse response = error.networkResponse;
        return response != null ? response.statusCode : -1;
    }

    private static String messageFor(VolleyError error) {
        int status = statusCodeOf(error);
        if (status == -1) {
            return "Sin conexión. Revisa tu internet e intenta de nuevo.";
        }
        switch (status) {
            case 401:
                return "Tu sesión expiró. Vuelve a iniciar sesión.";
            case 422:
                return "El rango de fechas no es válido (máximo " + MAX_RANGE_DAYS + " días).";
            default:
                return "No se pudieron cargar los abonos (error " + status + ").";
        }
    }

    private void renderDateRange() {
        String start = DateFormats.apiToDisplay(startDate);
        String end = DateFormats.apiToDisplay(endDate);
        binding.tvDateRange.setText(startDate.equals(endDate) ? start : start + " – " + end);
    }

    private void showLoading() {
        binding.progressBar.setVisibility(View.VISIBLE);
        binding.rvPayments.setVisibility(View.GONE);
        binding.layoutEmptyState.setVisibility(View.GONE);
        binding.layoutErrorState.setVisibility(View.GONE);
        binding.tvPaymentsTotal.setText("—");
        binding.tvPaymentsCount.setText("—");
    }

    private void showPayments(List<Payment> payments) {
        double total = 0;
        for (Payment payment : payments) {
            total += payment.getAmount();
        }
        adapter.submitList(payments);

        binding.progressBar.setVisibility(View.GONE);
        binding.layoutErrorState.setVisibility(View.GONE);
        binding.tvPaymentsTotal.setText(MoneyFormat.lempiras(total));
        binding.tvPaymentsCount.setText(String.format(Locale.US, "%d", payments.size()));
        binding.rvPayments.setVisibility(payments.isEmpty() ? View.GONE : View.VISIBLE);
        binding.layoutEmptyState.setVisibility(payments.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showError(String message, boolean isSessionExpired) {
        sessionExpired = isSessionExpired;
        binding.progressBar.setVisibility(View.GONE);
        binding.rvPayments.setVisibility(View.GONE);
        binding.layoutEmptyState.setVisibility(View.GONE);
        binding.tvErrorMessage.setText(message);
        // Con la sesión expirada reintentar fallaría igual: se ofrece volver al login.
        binding.btnRetry.setText(isSessionExpired ? "Iniciar sesión" : "Reintentar");
        binding.layoutErrorState.setVisibility(View.VISIBLE);
        binding.tvPaymentsTotal.setText("—");
        binding.tvPaymentsCount.setText("—");
    }
}
